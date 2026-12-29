package uz.osoncode.zeebeorch.runtime.scala.sandbox;

import java.time.Duration;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uz.osoncode.zeebeorch.runtime.enums.KillReason;
import uz.osoncode.zeebeorch.runtime.exception.SandboxKilledException;
import uz.osoncode.zeebeorch.runtime.sandbox.GuestInput;
import uz.osoncode.zeebeorch.runtime.sandbox.HostCalls;
import uz.osoncode.zeebeorch.runtime.sandbox.LimitedRun;
import uz.osoncode.zeebeorch.runtime.sandbox.Sandbox;
import uz.osoncode.zeebeorch.runtime.scala.exception.GuestEndedException;
import uz.osoncode.zeebeorch.sandbox.enums.EndReason;

/** Runs one version. Each job that runs at the same time as others gets a program of its own; programs are used again. */
@Slf4j
class ScalaSandbox implements Sandbox {

    private static final Map<EndReason, KillReason> REASONS = Map.of(EndReason.CPU, KillReason.CPU, EndReason.MEMORY, KillReason.MEMORY, EndReason.OTHER, KillReason.OTHER);

    private final GuestPrograms programs;
    private final GuestStart start;
    private final Duration limit;
    private final JsonMapper json;
    private final Deque<GuestProgram> idle = new ConcurrentLinkedDeque<>();
    private volatile boolean closed;

    ScalaSandbox(GuestPrograms programs, GuestStart start, Duration limit, JsonMapper json) {
        this.programs = programs;
        this.start = start;
        this.limit = limit;
        this.json = json;
    }

    /** What the program gets. The variables are a text, because the JSON library there would round large numbers. */
    private record Task(JsonNode job, String variables, JsonNode secrets) {
    }

    @Override
    public String run(GuestInput input, HostCalls calls) throws InterruptedException {
        String task = toTask(input);
        CountedCalls counted = new CountedCalls(calls);
        GuestProgram program = idle.poll();
        if (program != null) {
            try {
                return run(program, task, counted);
            } catch (GuestEndedException e) {
                if (counted.any() || e.end().reason() != EndReason.OTHER) {
                    throw killed(e);
                }
                // it has no other way out than calls, so nothing happened; most likely it had ended while it was idle
                log.info("an idle program was gone, a new one takes the job: reason={}", e.getMessage());
            }
        }
        try {
            return run(programs.start(start), task, counted);
        } catch (GuestEndedException e) {
            throw killed(e);
        }
    }

    @Override
    public void close() {
        closed = true;
        for (GuestProgram program = idle.poll(); program != null; program = idle.poll()) {
            program.close();
        }
    }

    /** Starts the first program, which also shows whether the code can be loaded. */
    void requireSound() throws InterruptedException {
        idle.add(programs.start(start));
    }

    private String run(GuestProgram program, String task, HostCalls calls) throws InterruptedException {
        boolean finished = false;
        try {
            String answer = LimitedRun.run("scala-job", limit, () -> program.run(task, calls));
            finished = true;
            return answer;
        } finally {
            if (finished && !closed) {
                idle.push(program);
            } else {
                calls.abort();
                program.close();
            }
        }
    }

    private String toTask(GuestInput input) {
        ObjectNode job = (ObjectNode) json.readTree(input.jobJson());
        JsonNode variables = job.remove("variables");
        return json.writeValueAsString(new Task(job, variables == null || variables.isNull() ? "{}" : variables.toString(), json.readTree(input.secretsJson())));
    }

    private static SandboxKilledException killed(GuestEndedException e) {
        return new SandboxKilledException(REASONS.get(e.end().reason()), e.getMessage());
    }

    /** Remembers whether the program asked for anything. */
    @RequiredArgsConstructor
    private static final class CountedCalls implements HostCalls {

        private final HostCalls calls;
        private volatile boolean any;

        boolean any() {
            return any;
        }

        @Override
        public String call(String operation, String argumentsJson) {
            any = true;
            return calls.call(operation, argumentsJson);
        }

        @Override
        public void abort() {
            calls.abort();
        }
    }
}
