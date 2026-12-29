package uz.osoncode.zeebeorch.sandbox.user;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** For the container, where the sandbox may switch users. */
@Slf4j
public class SeparateUsers implements GuestUsers {

    /** Processes and threads count together. */
    private static final List<String> LIMITS = List.of("prlimit", "--nproc=512", "--nofile=512", "--core=0", "--");
    private static final int STOP_ATTEMPTS = 20;
    private static final Duration PAUSE = Duration.ofMillis(50);

    private static final Path PROCESSES = Path.of("/proc");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+");
    private static final Pattern USERS = Pattern.compile("^Uid:(.*)$", Pattern.MULTILINE);
    /** Such a process runs nothing any more, it only waits for its parent to notice. */
    private static final Pattern ENDED = Pattern.compile("^State:\\s+[ZX]", Pattern.MULTILINE);

    private final BlockingQueue<Integer> free;

    public SeparateUsers(int first, int count) {
        this.free = IntStream.range(first, first + count).boxed().collect(Collectors.toCollection(LinkedBlockingQueue::new));
    }

    @Override
    public GuestUser take() {
        Integer id = free.poll();
        if (id == null) {
            throw new IllegalStateException("the sandbox runs as many programs as it can");
        }
        return new SeparateUser(id);
    }

    @RequiredArgsConstructor
    private final class SeparateUser implements GuestUser {

        private final int id;

        @Override
        public List<String> prefix() {
            return Stream.concat(LIMITS.stream(), become().stream()).toList();
        }

        @Override
        public void share(Path path, boolean writable) throws IOException {
            Files.setAttribute(path, "unix:gid", id);
            String group = MessageFormat.format("r{0}{1}", writable ? "w" : "-", Files.isDirectory(path) ? "x" : "-");
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(MessageFormat.format("rwx{0}---", group)));
        }

        @Override
        public void empty(Path folder) {
            // folders inside of it may belong to the user alone
            run(Stream.concat(become().stream(), Stream.of("find", folder.toString(), "-mindepth", "1", "-delete")).toList());
        }

        @Override
        public boolean stopAll() {
            for (int attempt = 0; attempt < STOP_ATTEMPTS; attempt++) {
                // the kernel sends it to all processes of the user at once, so none can start others in between. The one of the
                // shell, because the program of the same name reads its arguments differently from system to system
                run(Stream.concat(become().stream(), Stream.of("sh", "-c", "kill -KILL -1")).toList());
                // its result says nothing: it is a success, too, when the kernel only kept it from reaching other users
                if (!hasPrograms()) {
                    return true;
                }
                pause();
            }
            log.error("programs of a guest user do not stop: user={}", id);
            return false;
        }

        private boolean hasPrograms() {
            try (Stream<Path> processes = Files.list(PROCESSES)) {
                return processes.filter(folder -> NUMBER.matcher(folder.getFileName().toString()).matches()).anyMatch(this::isMine);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private boolean isMine(Path process) {
            try {
                String status = Files.readString(process.resolve("status"));
                return !ENDED.matcher(status).find() && USERS.matcher(status).results().anyMatch(found -> List.of(found.group(1).trim().split("\\s+")).contains(String.valueOf(id)));
            } catch (IOException e) {
                // it ended just now
                return false;
            }
        }

        @Override
        public void close() {
            // otherwise the next program would share a user with what is left
            if (stopAll()) {
                free.add(id);
            }
        }

        private List<String> become() {
            String text = String.valueOf(id);
            return List.of("setpriv", "--reuid", text, "--regid", text, "--clear-groups", "--no-new-privs", "--");
        }
    }

    private static int run(List<String> command) {
        try {
            return new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start().waitFor();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
    }

    private static void pause() {
        try {
            Thread.sleep(PAUSE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
