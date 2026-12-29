package uz.osoncode.zeebeorch.sandbox;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.sandbox.enums.EndReason;
import uz.osoncode.zeebeorch.sandbox.enums.LineKind;
import uz.osoncode.zeebeorch.sandbox.protocol.End;
import uz.osoncode.zeebeorch.sandbox.protocol.Line;
import uz.osoncode.zeebeorch.sandbox.protocol.LineConnection;
import uz.osoncode.zeebeorch.sandbox.protocol.StartRequest;

/** One connection of the runtime, with the guest program that belongs to it. When either ends, so does the other. */
@Slf4j
final class GuestSession {

    /** The JVM exits with this when {@code ExitOnOutOfMemoryError} is set. */
    private static final int OUT_OF_MEMORY = 3;
    private static final int MAX_ERROR_LINES = 50;
    private static final Duration END_LIMIT = Duration.ofSeconds(5);
    /** For starting the program, before its first job. */
    private static final Duration START_CPU = Duration.ofSeconds(15);

    private final LineConnection runtime;
    private final StartRequest request;
    private final Process process;
    private final LineConnection guest;
    private final AtomicReference<End> end = new AtomicReference<>();
    private CpuWatch cpu;

    GuestSession(LineConnection runtime, StartRequest request, Process process) {
        this.runtime = runtime;
        this.request = request;
        this.process = process;
        this.guest = new LineConnection(process.getInputStream(), process.getOutputStream(), process::destroyForcibly);
    }

    /** Runs until one side ends. */
    void run(JsonMapper json) throws InterruptedException {
        try (CpuWatch watch = new CpuWatch(process.toHandle(), START_CPU, this::tooMuchCpu)) {
            cpu = watch;
            Thread errors = Thread.ofVirtual().start(this::logErrors);
            Thread input = Thread.ofVirtual().start(this::passToGuest);
            passToRuntime();
            process.destroyForcibly();
            process.waitFor(END_LIMIT.toMillis(), TimeUnit.MILLISECONDS);
            errors.join(END_LIMIT);
            tellEnd(json);
            input.interrupt();
        }
    }

    private void passToGuest() {
        try {
            for (Optional<Line> line = runtime.read(); line.isPresent(); line = runtime.read()) {
                guest.write(line.get());
            }
        } catch (IOException e) {
            log.debug("the runtime or the guest program is gone: {}", e.getMessage());
        }
        // the runtime closes the connection to stop the program
        process.destroyForcibly();
    }

    private void passToRuntime() {
        try {
            for (Optional<Line> line = guest.read(); line.isPresent(); line = guest.read()) {
                if (!line.get().kind().fromGuest()) {
                    end.compareAndSet(null, new End(EndReason.OTHER, "it did not keep to the form of the conversation"));
                    return;
                }
                if (line.get().kind() == LineKind.READY || line.get().kind() == LineKind.DONE) {
                    cpu.restart(Duration.ofSeconds(request.cpuSeconds()));
                }
                runtime.write(line.get());
            }
        } catch (IOException e) {
            log.debug("the runtime or the guest program is gone: {}", e.getMessage());
        }
    }

    private void tooMuchCpu() {
        end.compareAndSet(null, new End(EndReason.CPU, MessageFormat.format("it used more than {0} seconds of processor time", String.valueOf(request.cpuSeconds()))));
        process.destroyForcibly();
    }

    private void tellEnd(JsonMapper json) {
        End how = end.get();
        if (how == null) {
            how = !process.isAlive() && process.exitValue() == OUT_OF_MEMORY ? new End(EndReason.MEMORY, MessageFormat.format("it used more than {0} MB of memory", String.valueOf(request.heapMb())))
                    : new End(EndReason.OTHER, "the program ended by itself");
        }
        try {
            runtime.write(new Line(LineKind.ENDED, json.writeValueAsString(how)));
        } catch (IOException e) {
            log.debug("the runtime is gone already: {}", e.getMessage());
        }
    }

    /** What the code prints goes to the runtime as log calls. This is only what the JVM itself has to say. */
    private void logErrors() {
        try (BufferedReader lines = process.errorReader(StandardCharsets.UTF_8)) {
            int count = 0;
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                if (count++ < MAX_ERROR_LINES) {
                    log.info("guest program: {}", line);
                }
            }
        } catch (IOException e) {
            log.debug("the guest program is gone: {}", e.getMessage());
        }
    }
}
