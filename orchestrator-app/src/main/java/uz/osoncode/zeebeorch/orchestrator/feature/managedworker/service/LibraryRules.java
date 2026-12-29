package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.service;

import java.text.MessageFormat;
import java.util.EnumMap;
import java.util.Map;
import java.util.regex.Pattern;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;

/**
 * How a language names third-party libraries. Versions are always exact: ranges would make the same version of a worker mean different code on different days.
 *
 * @param example what a right name and version look like.
 */
record LibraryRules(Pattern name, Pattern version, String example) {

    private static final Map<WorkerLanguage, LibraryRules> BY_LANGUAGE = new EnumMap<>(Map.of(
            WorkerLanguage.JAVASCRIPT, new LibraryRules(Pattern.compile("(@[a-z0-9~-][a-z0-9._~-]*/)?[a-z0-9~-][a-z0-9._~-]*"), Pattern.compile("\\d+\\.\\d+\\.\\d+(-[0-9A-Za-z.-]+)?"), "date-fns 4.1.0 or @noble/hashes 2.0.1"),
            WorkerLanguage.SCALA, new LibraryRules(Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*::?[A-Za-z0-9][A-Za-z0-9._-]*"), Pattern.compile("(?i)(?!.*-SNAPSHOT$)\\d[0-9a-z._-]*(\\+[0-9a-z.-]+)?"), "org.typelevel::cats-core 2.13.0 or org.apache.commons:commons-text 1.14.0")));

    static LibraryRules of(WorkerLanguage language) {
        return BY_LANGUAGE.get(language);
    }

    /** @throws OrchestratorException when a name or version is not in the right form. */
    void require(Map<String, String> libraries) {
        libraries.forEach((library, number) -> {
            if (!name.matcher(library).matches() || !version.matcher(number).matches()) {
                throw OrchestratorException.invalid(MessageFormat.format("{0} {1} is not a library with an exact version, such as {2}", library, number, example));
            }
        });
    }
}
