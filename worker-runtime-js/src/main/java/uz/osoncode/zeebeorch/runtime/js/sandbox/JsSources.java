package uz.osoncode.zeebeorch.runtime.js.sandbox;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.graalvm.polyglot.Source;

/** The JavaScript that runs in every context. */
final class JsSources {

    static final String LANGUAGE = "js";
    static final Source GLOBALS = resource("globals.js");
    static final Source WORKER = resource("worker.js");

    private static final String MODULE = "application/javascript+module";

    private JsSources() {
    }

    /** @param code a module without imports, because the builder put everything into it. */
    static Source module(String code) {
        try {
            return Source.newBuilder(LANGUAGE, code, "bundle.mjs").mimeType(MODULE).build();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Source resource(String name) {
        try (InputStream content = Objects.requireNonNull(JsSources.class.getResourceAsStream(name), name)) {
            return Source.newBuilder(LANGUAGE, new String(content.readAllBytes(), StandardCharsets.UTF_8), name).internal(true).build();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
