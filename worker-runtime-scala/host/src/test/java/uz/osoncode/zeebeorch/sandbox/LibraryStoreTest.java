package uz.osoncode.zeebeorch.sandbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIOException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryStoreTest {

    private static final byte[] CONTENT = "abc".getBytes();
    private static final String CHECKSUM = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @TempDir
    private Path folder;
    private LibraryStore store;

    @BeforeEach
    void open() throws IOException {
        store = new LibraryStore(folder);
    }

    @Test
    void shouldAskForALibraryOnce_whileAnyProgramUsesIt() throws IOException {
        LibraryStore.Loan first = store.borrow(List.of(CHECKSUM));
        assertThat(first.missing()).containsExactly(CHECKSUM);
        first.add(CHECKSUM, CONTENT);
        LibraryStore.Loan second = store.borrow(List.of(CHECKSUM));
        assertThat(second.missing()).isEmpty();

        first.close();
        assertThat(second.files()).singleElement().satisfies(file -> assertThat(file).hasBinaryContent(CONTENT));
        second.close();

        assertThat(stored()).isEmpty();
        assertThat(store.borrow(List.of(CHECKSUM)).missing()).containsExactly(CHECKSUM);
    }

    @Test
    void shouldServeBoth_whenTwoProgramsBringTheSameLibrary() throws IOException {
        LibraryStore.Loan first = store.borrow(List.of(CHECKSUM));
        LibraryStore.Loan second = store.borrow(List.of(CHECKSUM));

        first.add(CHECKSUM, CONTENT);
        second.add(CHECKSUM, CONTENT);
        first.close();

        assertThat(second.files()).allSatisfy(file -> assertThat(file).exists());
        assertThat(stored()).hasSize(1);
    }

    @Test
    void shouldRefuseALibrary_whenItIsNotWhatWasAskedFor() throws IOException {
        LibraryStore.Loan loan = store.borrow(List.of(CHECKSUM));

        assertThatIOException().isThrownBy(() -> loan.add(CHECKSUM, new byte[] {1})).withMessageContaining("checksum");
        assertThat(stored()).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> store.borrow(List.of("../../etc/passwd")));
    }

    private List<Path> stored() throws IOException {
        try (Stream<Path> files = Files.list(folder.resolve(LibraryStore.FOLDER))) {
            return files.toList();
        }
    }
}
