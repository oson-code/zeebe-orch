package uz.osoncode.zeebeorch.sandbox.protocol;

import java.text.MessageFormat;
import java.util.List;
import uz.osoncode.zeebeorch.sandbox.enums.GuestKind;

/**
 * Asks the sandbox for a guest program.
 *
 * @param archive    the compiled worker; null for the compiler.
 * @param libraries  the SHA-256 checksums of the third-party libraries its code uses. The sandbox asks for those it does not have.
 * @param heapMb     its memory.
 * @param cpuSeconds processor time for each job.
 */
public record StartRequest(GuestKind kind, byte[] archive, List<String> libraries, int heapMb, int cpuSeconds) {

    @Override
    public String toString() {
        return MessageFormat.format("StartRequest[{0}]", kind);
    }
}
