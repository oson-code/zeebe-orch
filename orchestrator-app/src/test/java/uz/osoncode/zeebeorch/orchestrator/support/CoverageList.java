package uz.osoncode.zeebeorch.orchestrator.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The published list of what Camunda offers and how to get it here: docs/zeebe-coverage.md. */
public final class CoverageList {

    private static final Pattern ROW = Pattern.compile("^\\| `([^`]+)` \\| ([^|]+) \\| ([^|]+) \\|$");

    private CoverageList() {
    }

    /** A line of the list. */
    public record Row(String name, String offered, String proof) {
    }

    /** @param heading the section to read. */
    public static List<Row> read(String heading) {
        try {
            String text = Files.readString(Path.of("..", "docs", "zeebe-coverage.md"));
            String section = text.substring(text.indexOf(MessageFormat.format("## {0}", heading)));
            int end = section.indexOf("\n## ", 3);
            return (end < 0 ? section : section.substring(0, end)).lines().map(ROW::matcher).filter(Matcher::matches).map(row -> new Row(row.group(1), row.group(2).trim(), row.group(3).trim())).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
