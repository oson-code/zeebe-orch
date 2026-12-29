package uz.osoncode.zeebeorch.runtime.js.sandbox;

import java.io.InputStream;
import java.io.OutputStream;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Locale;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Engine;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.SandboxPolicy;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyExecutable;
import uz.osoncode.zeebeorch.api.runtime.VersionLimits;
import uz.osoncode.zeebeorch.runtime.enums.KillReason;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;
import uz.osoncode.zeebeorch.runtime.exception.SandboxKilledException;
import uz.osoncode.zeebeorch.runtime.sandbox.GuestInput;
import uz.osoncode.zeebeorch.runtime.sandbox.HostCalls;
import uz.osoncode.zeebeorch.runtime.sandbox.LimitedRun;
import uz.osoncode.zeebeorch.runtime.sandbox.Sandbox;

/**
 * Runs one version. All its jobs share an engine with memory of its own, apart from the host and from other versions. Each job
 * gets a new context, so nothing stays behind in global variables.
 */
@Slf4j
class JsSandbox implements Sandbox {

    /** What the engine itself needs, besides the memory of the jobs. */
    private static final int ENGINE_MB = 128;
    private static final Duration CHECK_LIMIT = Duration.ofSeconds(20);
    private static final Duration STOP_LIMIT = Duration.ofSeconds(10);
    private static final String ON = "true";

    private final Source code;
    private final VersionLimits limits;
    private final Engine engine;

    JsSandbox(Source code, VersionLimits limits) {
        this.code = code;
        this.limits = limits;
        this.engine = Engine.newBuilder(JsSources.LANGUAGE).sandbox(SandboxPolicy.UNTRUSTED).in(InputStream.nullInputStream()).out(OutputStream.nullOutputStream()).err(OutputStream.nullOutputStream())
                .option("engine.MaxIsolateMemory", megabytes(ENGINE_MB + limits.heapMb() * (limits.concurrency() + 1)))
                .option("sandbox.MaxOutputStreamSize", "64KB").option("sandbox.MaxErrorStreamSize", "64KB").build();
    }

    @Override
    public String run(GuestInput input, HostCalls calls) throws InterruptedException {
        return withContext(calls, Duration.ofSeconds(limits.timeoutSeconds()), context -> answer(context, input, calls));
    }

    @Override
    public void close() {
        onPlatformThread("js-close", () -> engine.close(true));
    }

    /** Loads the code once without a job, to find mistakes before any job arrives. */
    void requireSound() {
        HostCalls none = new NoCalls();
        try {
            withContext(none, CHECK_LIMIT, context -> {
                prepare(context, none);
                Value exports = context.eval(code);
                if (!exports.hasMember("default") || !exports.getMember("default").canExecute()) {
                    throw new BrokenProgramException("the code has no default function; start it with: export default async function (job, ctx) { ... }");
                }
                return null;
            });
        } catch (PolyglotException e) {
            throw new BrokenProgramException(e.getMessage());
        } catch (SandboxKilledException e) {
            throw new BrokenProgramException(MessageFormat.format("the code cannot be loaded: {0}", e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BrokenProgramException("interrupted while loading the code");
        }
    }

    private String answer(Context context, GuestInput input, HostCalls calls) {
        Value start = prepare(context, calls);
        Value next = start.execute(context.eval(code), input.jobJson(), input.secretsJson());
        // promises go on after each call returns, and timers fire in the next one
        Value answer = next.execute();
        while (answer.isNull()) {
            answer = next.execute();
        }
        return answer.asString();
    }

    /** @return the function that starts the worker. */
    private static Value prepare(Context context, HostCalls calls) {
        ProxyExecutable call = arguments -> calls.call(arguments[0].asString(), arguments[1].asString());
        Value ask = context.eval(JsSources.GLOBALS).execute(call);
        return context.eval(JsSources.WORKER).execute(ask);
    }

    private <T> T withContext(HostCalls calls, Duration limit, Function<Context, T> work) throws InterruptedException {
        Context context = newContext();
        try {
            // the engine must never be entered from a virtual thread, and the caller may be one
            return LimitedRun.run("js-job", limit, () -> translated(work, context));
        } finally {
            calls.abort();
            // waits until nothing runs in it any more
            onPlatformThread("js-stop", () -> context.close(true));
        }
    }

    /** Waits for the end even when the caller is interrupted, because the code must not go on after its job. */
    private static void onPlatformThread(String name, Runnable work) {
        Thread thread = Thread.ofPlatform().name(name).daemon().start(work);
        boolean interrupted = false;
        long end = System.nanoTime() + STOP_LIMIT.toNanos();
        while (thread.isAlive() && System.nanoTime() < end) {
            try {
                thread.join(STOP_LIMIT);
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (thread.isAlive()) {
            log.error("the JavaScript engine does not stop: thread={}", name);
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private Context newContext() {
        return Context.newBuilder(JsSources.LANGUAGE).engine(engine).sandbox(SandboxPolicy.UNTRUSTED)
                .option("js.esm-eval-returns-exports", ON).option("js.load", "false").option("js.print", "false").option("js.graal-builtin", "false").option("js.console", "false")
                .option("sandbox.MaxHeapMemory", megabytes(limits.heapMb())).option("sandbox.MaxCPUTime", MessageFormat.format("{0}s", String.valueOf(limits.cpuSeconds())))
                .option("sandbox.MaxASTDepth", "2000").option("sandbox.MaxStackFrames", "2000").option("sandbox.MaxThreads", "1").build();
    }

    private static <T> T translated(Function<Context, T> work, Context context) {
        try {
            return work.apply(context);
        } catch (PolyglotException e) {
            throw rethrown(e);
        }
    }

    private static RuntimeException rethrown(PolyglotException e) {
        if (e.isResourceExhausted()) {
            return new SandboxKilledException(reasonOf(e.getMessage()), e.getMessage());
        }
        return e.isInternalError() ? new SandboxKilledException(KillReason.OTHER, "the JavaScript engine failed") : e;
    }

    /** The engine tells the reason only in words. */
    private static KillReason reasonOf(String message) {
        String text = message.toLowerCase(Locale.ROOT);
        if (text.contains("cpu time")) {
            return KillReason.CPU;
        }
        return text.contains("memory") || text.contains("heap") ? KillReason.MEMORY : KillReason.OTHER;
    }

    private static String megabytes(int count) {
        return MessageFormat.format("{0}MB", String.valueOf(count));
    }

    /** There is no job yet while the code is checked. */
    private static final class NoCalls implements HostCalls {

        @Override
        public String call(String operation, String argumentsJson) {
            return "random".equals(operation) ? "{\"ok\":true,\"value\":\"\"}" : "{\"ok\":false,\"type\":\"NoJob\",\"message\":\"this can only be used inside the function that handles a job\"}";
        }

        @Override
        public void abort() {
            // nothing can be waiting
        }
    }
}
