package uz.osoncode.zeebeorch.sandbox;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.MessageFormat;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;

/** Third-party libraries on disk: each only once, however many guest programs use it, and only while one does. */
@Slf4j
final class LibraryStore {

    /** Below the folder of the guest programs. */
    static final String FOLDER = "libraries";
    private static final Pattern CHECKSUM = Pattern.compile("[0-9a-f]{64}");

    private final Path folder;
    private final Map<String, Integer> uses = new HashMap<>();

    LibraryStore(Path parent) throws IOException {
        folder = Files.createDirectories(parent.resolve(FOLDER));
        // a guest program can open a library whose checksum it knows, but not see which others there are
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx--x--x"));
    }

    /** The libraries of one guest program, kept until it ends. */
    final class Loan implements AutoCloseable {

        private final List<String> checksums;
        private final List<String> missing;

        private Loan(List<String> checksums) {
            this.checksums = checksums;
            this.missing = checksums.stream().filter(checksum -> Files.notExists(file(checksum))).toList();
        }

        /** @return the checksums of those that somebody has to {@link #add} first. */
        List<String> missing() {
            return missing;
        }

        /** @throws IOException also when the content is not what was asked for. */
        void add(String checksum, byte[] content) throws IOException {
            if (!checksum.equals(sha256(content))) {
                throw new IOException("a library does not match its checksum");
            }
            Path arriving = Files.write(folder.resolve(UUID.randomUUID().toString()), content);
            Files.setPosixFilePermissions(arriving, PosixFilePermissions.fromString("rw-r--r--"));
            Files.move(arriving, file(checksum), StandardCopyOption.ATOMIC_MOVE);
        }

        List<Path> files() {
            return checksums.stream().map(LibraryStore.this::file).toList();
        }

        @Override
        public void close() {
            giveBack(checksums);
        }
    }

    synchronized Loan borrow(List<String> checksums) {
        checksums.forEach(LibraryStore::requireChecksum);
        checksums.forEach(checksum -> uses.merge(checksum, 1, Integer::sum));
        return new Loan(checksums);
    }

    private synchronized void giveBack(List<String> checksums) {
        checksums.stream().filter(checksum -> uses.merge(checksum, -1, LibraryStore::remaining) == null).forEach(this::delete);
    }

    private static Integer remaining(int before, int change) {
        return before + change == 0 ? null : before + change;
    }

    private void delete(String checksum) {
        try {
            Files.deleteIfExists(file(checksum));
        } catch (IOException e) {
            log.warn("a library stays behind: checksum={}, reason={}", checksum, e.getMessage());
        }
    }

    private Path file(String checksum) {
        return folder.resolve(MessageFormat.format("{0}.jar", checksum));
    }

    private static void requireChecksum(String text) {
        if (!CHECKSUM.matcher(text).matches()) {
            throw new IllegalArgumentException("a library is named by its SHA-256 checksum");
        }
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java runtime has SHA-256", e);
        }
    }
}
