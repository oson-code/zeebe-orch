package uz.osoncode.zeebeorch.transport.adapter;

import java.util.Map;

/**
 * Connection settings of one broker.
 *
 * @param uri     the broker address in its native form, such as {@code redis://host:6379}.
 * @param options further settings, named per adapter. May hold credentials, so this is never logged.
 */
public record TransportSettings(String uri, Map<String, String> options) {

    public TransportSettings {
        options = options == null ? Map.of() : Map.copyOf(options);
    }

    /** @return the option, or the default when absent. */
    public String option(String name, String defaultValue) {
        return options.getOrDefault(name, defaultValue);
    }

    @Override
    public String toString() {
        return "TransportSettings[hidden]";
    }
}
