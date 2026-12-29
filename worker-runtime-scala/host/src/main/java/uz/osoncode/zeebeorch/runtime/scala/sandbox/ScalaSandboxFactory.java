package uz.osoncode.zeebeorch.runtime.scala.sandbox;

import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.api.runtime.Program;
import uz.osoncode.zeebeorch.api.runtime.VersionLimits;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;
import uz.osoncode.zeebeorch.runtime.sandbox.Sandbox;
import uz.osoncode.zeebeorch.runtime.sandbox.SandboxFactory;
import uz.osoncode.zeebeorch.runtime.scala.library.ScalaArtifact;
import uz.osoncode.zeebeorch.sandbox.enums.GuestKind;

/** Prepares Scala versions. */
@Component
@RequiredArgsConstructor
public class ScalaSandboxFactory implements SandboxFactory {

    private final GuestPrograms programs;
    private final JsonMapper json;

    @Override
    public WorkerLanguage language() {
        return WorkerLanguage.SCALA;
    }

    @Override
    public Sandbox open(Assignment assignment, Program program) {
        VersionLimits limits = assignment.limits();
        ScalaArtifact artifact = ScalaArtifact.of(program.artifact());
        ScalaSandbox sandbox = new ScalaSandbox(programs, new GuestStart(GuestKind.WORKER, artifact.worker(), artifact.libraries(), limits.heapMb(), limits.cpuSeconds()), Duration.ofSeconds(limits.timeoutSeconds()), json);
        try {
            sandbox.requireSound();
            return sandbox;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BrokenProgramException("interrupted while starting the program");
        }
    }
}
