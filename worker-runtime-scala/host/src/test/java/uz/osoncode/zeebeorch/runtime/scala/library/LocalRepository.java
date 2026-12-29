package uz.osoncode.zeebeorch.runtime.scala.library;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.stream.Collectors;

/** A Maven repository in a folder. Artifacts are written as {@code group:name:version}. */
final class LocalRepository {

    private final Path folder;

    LocalRepository(Path folder) {
        this.folder = folder;
    }

    URI uri() {
        return folder.toUri();
    }

    /** Adds a library whose content is its own name. */
    LocalRepository with(String artifact, String... needs) throws IOException {
        return with(artifact, artifact.getBytes(StandardCharsets.UTF_8), needs);
    }

    LocalRepository with(String artifact, byte[] content, String... needs) throws IOException {
        String[] parts = artifact.split(":");
        Path place = Files.createDirectories(folder.resolve(parts[0].replace('.', '/')).resolve(parts[1]).resolve(parts[2]));
        String file = MessageFormat.format("{0}-{1}", parts[1], parts[2]);
        Files.write(place.resolve(MessageFormat.format("{0}.jar", file)), content);
        Files.writeString(place.resolve(MessageFormat.format("{0}.pom", file)), MessageFormat.format("<project><modelVersion>4.0.0</modelVersion>{0}<dependencies>{1}</dependencies></project>", coordinates(artifact),
                Arrays.stream(needs).map(need -> MessageFormat.format("<dependency>{0}</dependency>", coordinates(need))).collect(Collectors.joining())));
        return this;
    }

    private static String coordinates(String artifact) {
        return MessageFormat.format("<groupId>{0}</groupId><artifactId>{1}</artifactId><version>{2}</version>", (Object[]) artifact.split(":"));
    }
}
