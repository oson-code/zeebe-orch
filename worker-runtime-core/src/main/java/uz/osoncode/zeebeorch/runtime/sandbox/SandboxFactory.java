package uz.osoncode.zeebeorch.runtime.sandbox;

import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.api.runtime.Program;

/** Prepares the code of a version. Each language has one. */
public interface SandboxFactory {

    WorkerLanguage language();

    /**
     * @param assignment the version, with its limits.
     * @param program    its code.
     * @throws BrokenProgramException when the code cannot run at all, for example because of a syntax error.
     */
    Sandbox open(Assignment assignment, Program program);
}
