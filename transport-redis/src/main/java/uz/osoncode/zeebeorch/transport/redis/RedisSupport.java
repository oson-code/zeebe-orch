package uz.osoncode.zeebeorch.transport.redis;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.TimeoutOptions;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import uz.osoncode.zeebeorch.transport.adapter.InboundMessage;
import uz.osoncode.zeebeorch.transport.adapter.OutboundMessage;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/** Connection setup and the layout of a stream entry: field {@code body}, and one field per header with a prefix. */
final class RedisSupport {

    static final RedisCodec<String, byte[]> CODEC = RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE);

    private static final String BODY = "body";
    private static final String HEADER_PREFIX = "h:";
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(10);

    private RedisSupport() {
    }

    static RedisClient client(TransportSettings settings) {
        RedisURI uri = RedisURI.create(settings.uri());
        uri.setTimeout(COMMAND_TIMEOUT);
        RedisClient client = RedisClient.create(uri);
        client.setOptions(ClientOptions.builder()
                .socketOptions(SocketOptions.builder().connectTimeout(Duration.ofSeconds(5)).keepAlive(true).build())
                .timeoutOptions(TimeoutOptions.enabled(COMMAND_TIMEOUT))
                // the outbox repeats failed messages, so none need to queue up here while Redis is away
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .build());
        return client;
    }

    static Map<String, byte[]> fields(OutboundMessage message) {
        Map<String, byte[]> fields = new HashMap<>();
        fields.put(BODY, message.body());
        message.headers().forEach((name, value) -> fields.put(HEADER_PREFIX.concat(name), value.getBytes(StandardCharsets.UTF_8)));
        return fields;
    }

    static InboundMessage message(Map<String, byte[]> fields) {
        Map<String, String> headers = new HashMap<>();
        fields.forEach((name, value) -> {
            if (name.startsWith(HEADER_PREFIX)) {
                headers.put(name.substring(HEADER_PREFIX.length()), new String(value, StandardCharsets.UTF_8));
            }
        });
        return new InboundMessage(fields.getOrDefault(BODY, new byte[0]), headers);
    }
}
