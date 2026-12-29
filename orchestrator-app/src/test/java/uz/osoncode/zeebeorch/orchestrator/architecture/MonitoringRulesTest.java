package uz.osoncode.zeebeorch.orchestrator.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** A dashboard or alert with a misspelt metric stays silent instead of failing, so names are compared here. */
class MonitoringRulesTest {

    private static final Path ROOT = Path.of("..");
    private static final Pattern IN_CODE = Pattern.compile("\"(zeebe\\.orch\\.[a-z.]+)\"");
    private static final Pattern IN_CONFIG = Pattern.compile("zeebe_orch_[a-z_]+");
    /** What Prometheus adds to a name for units and kinds of metrics. */
    private static final Pattern SUFFIX = Pattern.compile("(_seconds)?(_total|_bucket|_count|_sum|_max)?$");

    @Test
    void shouldUseTheNamesOfTheCode_inDashboardsAndAlerts() {
        Set<String> recorded = find(ROOT, "src/main/java", ".java", IN_CODE).stream().map(name -> name.replace('.', '_')).collect(Collectors.toCollection(TreeSet::new));
        Set<String> shown = find(ROOT.resolve("deploy/config"), "", ".json", IN_CONFIG);
        shown.addAll(find(ROOT.resolve("deploy/config/prometheus"), "", ".yaml", IN_CONFIG));

        Set<String> names = shown.stream().map(name -> SUFFIX.matcher(name).replaceFirst("")).collect(Collectors.toCollection(TreeSet::new));
        assertThat(names).isEqualTo(recorded);
    }

    private static Set<String> find(Path folder, String inside, String ending, Pattern pattern) {
        try (Stream<Path> files = Files.find(folder, 20, (path, attributes) -> attributes.isRegularFile() && path.toString().endsWith(ending) && path.toString().contains(inside) && !path.toString().contains("/.cache/"))) {
            return files.flatMap(path -> pattern.matcher(read(path)).results().map(found -> found.group(found.groupCount())).toList().stream()).collect(Collectors.toCollection(TreeSet::new));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
