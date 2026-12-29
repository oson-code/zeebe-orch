package uz.osoncode.zeebeorch.runtime.scala.build;

import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.runtime.exception.SandboxKilledException;
import uz.osoncode.zeebeorch.runtime.sandbox.HostCalls;
import uz.osoncode.zeebeorch.runtime.sandbox.LimitedRun;
import uz.osoncode.zeebeorch.runtime.scala.config.SandboxProperties;
import uz.osoncode.zeebeorch.runtime.scala.exception.GuestEndedException;
import uz.osoncode.zeebeorch.runtime.scala.library.Library;
import uz.osoncode.zeebeorch.runtime.scala.sandbox.GuestProgram;
import uz.osoncode.zeebeorch.runtime.scala.sandbox.GuestPrograms;
import uz.osoncode.zeebeorch.runtime.scala.sandbox.GuestStart;
import uz.osoncode.zeebeorch.sandbox.enums.GuestKind;

/** Compiles workers. The compiler runs in the sandbox too, because macros let the author of a worker run code in it. */
@Component
@RequiredArgsConstructor
public class ScalaCompiler {

    private final GuestPrograms programs;
    private final SandboxProperties properties;
    private final JsonMapper json;

    /**
     * The result.
     *
     * @param artifact the compiled worker without its libraries, or null after a failure.
     * @param log      the messages of the compiler.
     */
    public record Compiled(byte[] artifact, String log) {
    }

    /** @param libraries what the code may import. */
    public Compiled compile(String sourceCode, List<Library> libraries) throws InterruptedException {
        int cpuSeconds = Math.toIntExact(properties.compileTimeout().toSeconds());
        try (GuestProgram compiler = programs.start(new GuestStart(GuestKind.COMPILER, null, libraries, properties.compilerMemoryMb(), cpuSeconds))) {
            String result = LimitedRun.run("scala-compile", properties.compileTimeout(), () -> compiler.run(json.writeValueAsString(Map.of("source", sourceCode)), new NoCalls()));
            return json.readValue(result, Compiled.class);
        } catch (GuestEndedException | SandboxKilledException e) {
            return new Compiled(null, MessageFormat.format("The compiler was stopped: {0}", e.getMessage()));
        }
    }

    /** The compiler has nothing to ask for. */
    private static final class NoCalls implements HostCalls {

        @Override
        public String call(String operation, String argumentsJson) {
            return "{\"ok\":false,\"type\":\"NoJob\",\"message\":\"nothing can be called while compiling\"}";
        }

        @Override
        public void abort() {
            // nothing can be waiting
        }
    }
}
