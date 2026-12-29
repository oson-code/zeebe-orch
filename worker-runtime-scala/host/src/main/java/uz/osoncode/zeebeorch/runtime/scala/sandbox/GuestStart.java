package uz.osoncode.zeebeorch.runtime.scala.sandbox;

import java.util.List;
import uz.osoncode.zeebeorch.runtime.scala.library.Library;
import uz.osoncode.zeebeorch.sandbox.enums.GuestKind;
import uz.osoncode.zeebeorch.sandbox.protocol.StartRequest;

/**
 * A program to start in the sandbox.
 *
 * @param archive    the compiled worker; null for the compiler.
 * @param libraries  third-party libraries for its code.
 * @param heapMb     its memory.
 * @param cpuSeconds processor time for each job.
 */
public record GuestStart(GuestKind kind, byte[] archive, List<Library> libraries, int heapMb, int cpuSeconds) {

    /** The libraries go only by their checksums, because the sandbox may have them already. */
    StartRequest toRequest() {
        return new StartRequest(kind, archive, libraries.stream().map(Library::checksum).distinct().toList(), heapMb, cpuSeconds);
    }
}
