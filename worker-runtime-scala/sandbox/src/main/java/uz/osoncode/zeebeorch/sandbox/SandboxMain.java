package uz.osoncode.zeebeorch.sandbox;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import uz.osoncode.zeebeorch.sandbox.user.GuestUsers;
import uz.osoncode.zeebeorch.sandbox.user.SeparateUsers;
import uz.osoncode.zeebeorch.sandbox.user.SharedUser;

/** Starts the sandbox. It belongs into a container of its own, without a network. */
@Slf4j
public final class SandboxMain {

    private static final Duration STOP_LIMIT = Duration.ofSeconds(5);

    private SandboxMain() {
    }

    public static void main(String[] arguments) throws IOException {
        SandboxSettings settings = SandboxSettings.of(System.getenv());
        SandboxServer sandbox = new SandboxServer(settings, usersOf(settings));
        Runtime.getRuntime().addShutdownHook(Thread.ofPlatform().unstarted(() -> close(sandbox)));
        log.info("the sandbox is ready: socket={}", settings.socket());
        sandbox.serve();
    }

    private static GuestUsers usersOf(SandboxSettings settings) {
        if (settings.firstUser() == 0) {
            log.warn("all workers run as the same Linux user and could look into each other; use this for development only");
            return new SharedUser();
        }
        SeparateUsers users = new SeparateUsers(settings.firstUser(), settings.users());
        try (GuestUsers.GuestUser first = users.take()) {
            requireWorks(first);
        }
        return users;
    }

    /** Better no sandbox than one whose walls are missing. */
    private static void requireWorks(GuestUsers.GuestUser user) {
        try {
            Process program = new ProcessBuilder(Stream.concat(user.prefix().stream(), Stream.of("sh", "-c", "echo started; exec sleep 60")).toList()).redirectErrorStream(true).start();
            String output = program.inputReader(StandardCharsets.UTF_8).readLine();
            if (!"started".equals(output)) {
                throw new IllegalStateException(MessageFormat.format("cannot run programs as other users; the container needs the capabilities SETUID, SETGID, CHOWN and KILL: {0}", output));
            }
            if (!user.stopAll() || !program.waitFor(STOP_LIMIT.toMillis(), TimeUnit.MILLISECONDS)) {
                program.destroyForcibly();
                throw new IllegalStateException("cannot stop the programs of other users");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void close(SandboxServer sandbox) {
        try {
            sandbox.close();
        } catch (IOException e) {
            log.warn("the socket could not be removed: {}", e.getMessage());
        }
    }
}
