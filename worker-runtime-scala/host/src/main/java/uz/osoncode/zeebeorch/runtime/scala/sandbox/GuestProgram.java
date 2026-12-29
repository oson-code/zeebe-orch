package uz.osoncode.zeebeorch.runtime.scala.sandbox;

import java.io.IOException;
import java.text.MessageFormat;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;
import uz.osoncode.zeebeorch.runtime.sandbox.HostCalls;
import uz.osoncode.zeebeorch.runtime.scala.exception.GuestEndedException;
import uz.osoncode.zeebeorch.runtime.scala.library.Library;
import uz.osoncode.zeebeorch.sandbox.enums.EndReason;
import uz.osoncode.zeebeorch.sandbox.enums.LineKind;
import uz.osoncode.zeebeorch.sandbox.protocol.End;
import uz.osoncode.zeebeorch.sandbox.protocol.Line;
import uz.osoncode.zeebeorch.sandbox.protocol.LineConnection;

/** A program in the sandbox. It ends when this is closed. */
@Slf4j
public final class GuestProgram implements AutoCloseable {

    private static final TypeReference<List<String>> CHECKSUMS = new TypeReference<>() { };

    private final LineConnection connection;
    private final JsonMapper json;

    GuestProgram(LineConnection connection, JsonMapper json) {
        this.connection = connection;
        this.json = json;
    }

    /**
     * Waits until it is ready.
     *
     * @param libraries its libraries by checksum, in case the sandbox asks for some.
     * @throws BrokenProgramException when its code cannot be loaded.
     */
    void awaitReady(Map<String, Library> libraries) {
        Line line = next();
        if (line.kind() == LineKind.NEED) {
            json.readValue(line.body(), CHECKSUMS).forEach(checksum -> send(new Line(LineKind.LIBRARY, Base64.getEncoder().encodeToString(libraries.get(checksum).content()))));
            line = next();
        }
        if (line.kind() != LineKind.READY) {
            throw new BrokenProgramException(line.kind() == LineKind.BROKEN ? json.readValue(line.body(), String.class) : "it started in a strange way");
        }
    }

    /**
     * Gives it something to do and waits for the result.
     *
     * @param calls carries out what it asks for.
     * @throws GuestEndedException when it ends before.
     */
    public String run(String jobJson, HostCalls calls) {
        send(new Line(LineKind.JOB, jobJson));
        Line line = next();
        while (line.kind() == LineKind.CALL) {
            send(new Line(LineKind.REPLY, reply(line, calls)));
            line = next();
        }
        if (line.kind() != LineKind.DONE) {
            throw new GuestEndedException(new End(EndReason.OTHER, "it did not keep to the form of the conversation"));
        }
        return line.body();
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (IOException e) {
            // an exception would hide how the job ended
            log.warn("closing a sandbox failed: reason={}", e.toString());
        }
    }

    private String reply(Line line, HostCalls calls) {
        try {
            JsonNode call = json.readTree(line.body());
            return calls.call(call.path("operation").asString(""), call.path("arguments").toString());
        } catch (JacksonException e) {
            throw new GuestEndedException(new End(EndReason.OTHER, "it sent a call that is not JSON"));
        }
    }

    private void send(Line line) {
        try {
            connection.write(line);
        } catch (IOException e) {
            // reading tells more about the reason
            next();
        }
    }

    private Line next() {
        try {
            Line line = connection.read().orElseThrow(() -> new GuestEndedException(new End(EndReason.OTHER, "the sandbox went away")));
            if (line.kind() == LineKind.ENDED) {
                throw new GuestEndedException(json.readValue(line.body(), End.class));
            }
            return line;
        } catch (IOException e) {
            throw new GuestEndedException(new End(EndReason.OTHER, MessageFormat.format("the connection to the sandbox broke: {0}", e.getMessage())));
        }
    }
}
