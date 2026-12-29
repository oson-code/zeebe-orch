package uz.osoncode.zeebeorch.runtime.scala.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.text.MessageFormat;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Where third-party libraries come from.
 *
 * @param repository Maven Central, or a mirror of it.
 * @param username   for the repository, or empty.
 * @param password   for the repository, or empty.
 * @param timeout    how long the download for one build may take.
 * @param maxMb      how large the libraries of one version may be together. Each goes through the sandbox's memory once.
 */
@Validated
@ConfigurationProperties("libraries")
public record LibraryProperties(@NotNull @DefaultValue("https://repo1.maven.org/maven2") URI repository, @DefaultValue("") String username, @DefaultValue("") String password, @DefaultValue("3m") Duration timeout,
                                @Min(1) @Max(40) @DefaultValue("20") int maxMb) {

    @Override
    public String toString() {
        return MessageFormat.format("LibraryProperties[repository={0}]", repository);
    }
}
