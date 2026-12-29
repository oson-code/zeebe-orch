package uz.osoncode.zeebeorch.sandbox;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import uz.osoncode.zeebeorch.sandbox.user.GuestUsers;

/** The files of one guest program. */
@Slf4j
final class GuestFolder implements AutoCloseable {

    private static final String ARCHIVE = "worker.jar";

    private final Path path;
    private final GuestUsers.GuestUser user;

    /** @param archive the compiled worker, or null when the program writes files itself. */
    GuestFolder(Path parent, GuestUsers.GuestUser user, byte[] archive) throws IOException {
        this.user = user;
        path = Files.createDirectory(parent.resolve(UUID.randomUUID().toString()));
        if (archive != null) {
            Files.write(path.resolve(ARCHIVE), archive);
            user.share(path.resolve(ARCHIVE), false);
        }
        user.share(path, archive == null);
    }

    Path path() {
        return path;
    }

    Path archive() {
        return path.resolve(ARCHIVE);
    }

    @Override
    public void close() {
        user.empty(path);
        try (Stream<Path> files = Files.walk(path)) {
            files.sorted(Comparator.reverseOrder()).forEach(GuestFolder::delete);
        } catch (IOException | UncheckedIOException e) {
            log.warn("files of a guest program stay behind: folder={}, reason={}", path, e.getMessage());
        }
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
