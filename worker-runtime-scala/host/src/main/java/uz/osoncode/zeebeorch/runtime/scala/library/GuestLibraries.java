package uz.osoncode.zeebeorch.runtime.scala.library;

import java.text.MessageFormat;
import java.util.Collection;
import java.util.Set;
import lombok.experimental.UtilityClass;
import uz.osoncode.zeebeorch.runtime.scala.exception.LibraryException;

/** What every Scala worker has anyway. A second version of these beside the first would only break both. */
@UtilityClass
class GuestLibraries {

    /** A Maven artifact without its version. */
    record Artifact(String group, String name) {
    }

    static final Set<Artifact> ALL = Set.of(new Artifact("org.scala-lang", "scala-library"), new Artifact("org.scala-lang", "scala3-library_3"), new Artifact("com.lihaoyi", "geny_3"), new Artifact("com.lihaoyi", "ujson_3"),
            new Artifact("com.lihaoyi", "upack_3"), new Artifact("com.lihaoyi", "upickle-core_3"), new Artifact("com.lihaoyi", "upickle-implicits_3"), new Artifact("com.lihaoyi", "upickle_3"));

    /** @throws LibraryException when one of them is asked for. */
    static void requireOthers(Collection<Artifact> wanted) {
        wanted.stream().filter(ALL::contains).findFirst().ifPresent(artifact -> {
            throw new LibraryException(MessageFormat.format("Every worker has {0}:{1} already. Remove it from the libraries.", artifact.group(), artifact.name()));
        });
    }
}
