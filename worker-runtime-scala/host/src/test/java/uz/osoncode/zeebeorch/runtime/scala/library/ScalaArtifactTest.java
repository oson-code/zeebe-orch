package uz.osoncode.zeebeorch.runtime.scala.library;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;

class ScalaArtifactTest {

    @Test
    void shouldKeepTheWorkerAndTheOrderOfItsLibraries() {
        List<Library> libraries = IntStream.range(0, 12).mapToObj(i -> Library.of("core-1.0.jar", new byte[] {(byte) i})).toList();

        ScalaArtifact read = ScalaArtifact.of(new ScalaArtifact(new byte[] {7}, libraries).toBytes());

        assertThat(read.worker()).containsExactly(7);
        assertThat(read.libraries()).extracting(Library::name).containsOnly("core-1.0.jar");
        assertThat(read.libraries()).extracting(Library::checksum).containsExactlyElementsOf(libraries.stream().map(Library::checksum).toList());
    }

    @Test
    void shouldRefuse_whatIsNotABuild() {
        assertThatThrownBy(() -> ScalaArtifact.of(new byte[] {1, 2, 3})).isInstanceOf(BrokenProgramException.class);
    }
}
