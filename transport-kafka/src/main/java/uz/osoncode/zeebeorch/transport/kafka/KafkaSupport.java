package uz.osoncode.zeebeorch.transport.kafka;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.CommonClientConfigs;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/** Connection setup. Options whose names contain a dot go to the Kafka clients unchanged, such as {@code security.protocol}. */
final class KafkaSupport {

    private KafkaSupport() {
    }

    static Map<String, Object> config(TransportSettings settings, Map<String, Object> defaults) {
        Map<String, Object> config = new HashMap<>(defaults);
        settings.options().forEach((name, value) -> {
            if (name.contains(".")) {
                config.put(name, value);
            }
        });
        config.put(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, settings.uri());
        return config;
    }
}
