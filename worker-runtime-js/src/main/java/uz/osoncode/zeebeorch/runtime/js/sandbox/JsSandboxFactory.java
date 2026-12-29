package uz.osoncode.zeebeorch.runtime.js.sandbox;

import java.nio.charset.StandardCharsets;
import org.graalvm.polyglot.Source;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.api.runtime.Program;
import uz.osoncode.zeebeorch.runtime.sandbox.Sandbox;
import uz.osoncode.zeebeorch.runtime.sandbox.SandboxFactory;

/** Prepares JavaScript versions. */
@Component
public class JsSandboxFactory implements SandboxFactory {

    @Override
    public WorkerLanguage language() {
        return WorkerLanguage.JAVASCRIPT;
    }

    @Override
    public Sandbox open(Assignment assignment, Program program) {
        Source code = JsSources.module(new String(program.artifact(), StandardCharsets.UTF_8));
        JsSandbox sandbox = new JsSandbox(code, assignment.limits());
        try {
            sandbox.requireSound();
            return sandbox;
        } catch (RuntimeException e) {
            sandbox.close();
            throw e;
        }
    }
}
