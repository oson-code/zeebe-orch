package uz.osoncode.zeebeorch.sandbox;

import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.sandbox.enums.EndReason;
import uz.osoncode.zeebeorch.sandbox.enums.LineKind;
import uz.osoncode.zeebeorch.sandbox.protocol.End;
import uz.osoncode.zeebeorch.sandbox.protocol.Line;
import uz.osoncode.zeebeorch.sandbox.protocol.LineConnection;
import uz.osoncode.zeebeorch.sandbox.protocol.StartRequest;
import uz.osoncode.zeebeorch.sandbox.user.GuestUsers;

/** Takes connections and starts a guest program for each. */
@Slf4j
public final class SandboxServer implements AutoCloseable {

    private static final Set<PosixFilePermission> OWNER_AND_GROUP = PosixFilePermissions.fromString("rw-rw----");

    private final SandboxSettings settings;
    private final GuestUsers users;
    private final GuestCommand command;
    private final LibraryStore libraries;
    private final Lock fetching = new ReentrantLock();
    private final JsonMapper json = JsonMapper.builder().build();
    private final ServerSocketChannel server;
    private final ExecutorService sessions = Executors.newVirtualThreadPerTaskExecutor();

    public SandboxServer(SandboxSettings settings, GuestUsers users) throws IOException {
        this.settings = settings;
        this.users = users;
        this.command = new GuestCommand(settings);
        this.libraries = new LibraryStore(settings.folder());
        Files.deleteIfExists(settings.socket());
        server = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(settings.socket()));
        // the runtime is in the group; guest programs are not
        Files.setPosixFilePermissions(settings.socket(), OWNER_AND_GROUP);
    }

    /** Works until it is closed. */
    public void serve() throws IOException {
        try {
            while (true) {
                SocketChannel channel = server.accept();
                sessions.execute(() -> serve(channel));
            }
        } catch (ClosedChannelException e) {
            log.info("the sandbox stops");
        }
    }

    @Override
    public void close() throws IOException {
        server.close();
        sessions.shutdownNow();
        Files.deleteIfExists(settings.socket());
    }

    private void serve(SocketChannel channel) {
        try (LineConnection runtime = LineConnection.of(channel)) {
            Optional<Line> first = runtime.read();
            if (first.isPresent() && first.get().kind() == LineKind.START) {
                run(runtime, json.readValue(first.get().body(), StartRequest.class));
            }
        } catch (IOException | RuntimeException e) {
            log.warn("a guest program could not be started", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** One program after the other, because a large library takes several times its size in memory for a moment. */
    private void fetchMissing(LineConnection runtime, LibraryStore.Loan loan) throws IOException {
        if (loan.missing().isEmpty()) {
            return;
        }
        fetching.lock();
        try {
            runtime.write(new Line(LineKind.NEED, json.writeValueAsString(loan.missing())));
            for (String checksum : loan.missing()) {
                Line line = runtime.read().orElseThrow(() -> new IOException("the runtime went away"));
                loan.add(checksum, Base64.getDecoder().decode(line.body()));
            }
        } finally {
            fetching.unlock();
        }
    }

    private void run(LineConnection runtime, StartRequest request) throws IOException, InterruptedException {
        try (GuestUsers.GuestUser user = users.take(); LibraryStore.Loan loan = libraries.borrow(request.libraries()); GuestFolder folder = new GuestFolder(settings.folder(), user, request.archive())) {
            fetchMissing(runtime, loan);
            Process process = command.of(request, user, folder, loan.files()).start();
            try {
                new GuestSession(runtime, request, process).run(json);
            } finally {
                process.destroyForcibly();
                user.stopAll();
            }
        } catch (IllegalStateException | IOException e) {
            log.warn("a guest program could not be started: {}", e.toString());
            runtime.write(new Line(LineKind.ENDED, json.writeValueAsString(new End(EndReason.OTHER, e.getMessage()))));
        }
    }
}
