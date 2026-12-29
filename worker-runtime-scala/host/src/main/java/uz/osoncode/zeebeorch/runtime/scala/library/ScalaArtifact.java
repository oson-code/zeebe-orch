package uz.osoncode.zeebeorch.runtime.scala.library;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;

/**
 * What the orchestrator keeps of a built version: the compiled worker with its libraries, so that running it needs no download.
 *
 * @param worker the compiled worker.
 */
public record ScalaArtifact(byte[] worker, List<Library> libraries) {

    private static final String WORKER = "worker.jar";
    /** The number in front keeps the order, and files of the same name apart. */
    private static final String LIBRARY = "libraries/{0,number,000}-{1}";
    private static final int PREFIX_LENGTH = "libraries/000-".length();

    public byte[] toBytes() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            // the parts are compressed already
            zip.setLevel(Deflater.NO_COMPRESSION);
            add(zip, WORKER, worker);
            for (int i = 0; i < libraries.size(); i++) {
                add(zip, MessageFormat.format(LIBRARY, i, libraries.get(i).name()), libraries.get(i).content());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    /** @throws BrokenProgramException when it is something else. */
    public static ScalaArtifact of(byte[] bytes) {
        byte[] worker = null;
        List<Library> libraries = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().equals(WORKER)) {
                    worker = zip.readAllBytes();
                } else {
                    libraries.add(Library.of(entry.getName().substring(PREFIX_LENGTH), zip.readAllBytes()));
                }
            }
        } catch (IOException e) {
            throw new BrokenProgramException(MessageFormat.format("the build cannot be read: {0}", e.getMessage()));
        }
        if (worker == null) {
            throw new BrokenProgramException("the build cannot be read: there is no worker in it");
        }
        return new ScalaArtifact(worker, List.copyOf(libraries));
    }

    private static void add(ZipOutputStream zip, String name, byte[] content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content);
        zip.closeEntry();
    }
}
