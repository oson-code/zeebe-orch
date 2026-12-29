package uz.osoncode.zeebeorch.runtime.scala.sandbox;

import java.io.IOException;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.text.MessageFormat;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;
import uz.osoncode.zeebeorch.runtime.exception.SandboxKilledException;
import uz.osoncode.zeebeorch.runtime.sandbox.LimitedRun;
import uz.osoncode.zeebeorch.runtime.scala.config.SandboxProperties;
import uz.osoncode.zeebeorch.runtime.scala.exception.GuestEndedException;
import uz.osoncode.zeebeorch.runtime.scala.exception.SandboxUnavailableException;
import uz.osoncode.zeebeorch.runtime.scala.library.Library;
import uz.osoncode.zeebeorch.sandbox.enums.LineKind;
import uz.osoncode.zeebeorch.sandbox.protocol.Line;
import uz.osoncode.zeebeorch.sandbox.protocol.LineConnection;
import uz.osoncode.zeebeorch.sandbox.protocol.StartRequest;

/** Starts programs in the sandbox. */
@Component
@RequiredArgsConstructor
public class GuestPrograms {

    private final SandboxProperties properties;
    private final JsonMapper json;

    /** @return whether the sandbox seems to be there. */
    public boolean available() {
        return Files.exists(properties.socket());
    }

    /**
     * Starts a program and waits until it is ready.
     *
     * @throws BrokenProgramException      when its code cannot be loaded.
     * @throws SandboxUnavailableException when the sandbox does not answer.
     */
    public GuestProgram start(GuestStart start) throws InterruptedException {
        GuestProgram program = connect(start.toRequest());
        Map<String, Library> libraries = start.libraries().stream().collect(Collectors.toMap(Library::checksum, Function.identity(), (one, same) -> one));
        try {
            LimitedRun.run("guest-start", properties.startTimeout(), () -> {
                program.awaitReady(libraries);
                return null;
            });
            return program;
        } catch (GuestEndedException | SandboxKilledException e) {
            program.close();
            throw new BrokenProgramException(MessageFormat.format("the program did not start: {0}", e.getMessage()));
        } catch (InterruptedException | RuntimeException e) {
            program.close();
            throw e;
        }
    }

    private GuestProgram connect(StartRequest request) {
        try {
            LineConnection connection = LineConnection.of(SocketChannel.open(UnixDomainSocketAddress.of(properties.socket())));
            connection.write(new Line(LineKind.START, json.writeValueAsString(request)));
            return new GuestProgram(connection, json);
        } catch (IOException e) {
            throw new SandboxUnavailableException(MessageFormat.format("the sandbox does not answer: {0}", e.getMessage()), e);
        }
    }
}
