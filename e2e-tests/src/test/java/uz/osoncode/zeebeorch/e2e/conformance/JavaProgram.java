package uz.osoncode.zeebeorch.e2e.conformance;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** The Java client of this project, in a process of its own. */
final class JavaProgram implements WorkerProgram {

    private final Map<String, String> settings;
    private final File output;
    private Process process;

    JavaProgram() {
        this(Map.of());
    }

    /** @param settings further variables of its environment. */
    JavaProgram(Map<String, String> settings) {
        this.settings = settings;
        try {
            output = Files.createTempFile("conformance", ".log").toFile();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        output.deleteOnExit();
    }

    @Override
    public void start(Map<String, String> environment) {
        ProcessBuilder builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp", System.getProperty("java.class.path"), JavaWorker.class.getName()).redirectErrorStream(true).redirectOutput(output);
        builder.environment().putAll(environment);
        builder.environment().putAll(settings);
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void stop() {
        process.destroy();
        waitForEnd();
    }

    @Override
    public void kill() {
        if (process != null) {
            process.destroyForcibly();
            waitForEnd();
        }
    }

    @Override
    public String output() {
        try {
            return Files.readString(output.toPath());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void waitForEnd() {
        try {
            process.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
