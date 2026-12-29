package uz.osoncode.zeebeorch.transport.redis;

import io.lettuce.core.RedisBusyException;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisException;
import io.lettuce.core.RedisURI;
import io.lettuce.core.XAddArgs;
import io.lettuce.core.XGroupCreateArgs;
import io.lettuce.core.XReadArgs;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.models.stream.PendingMessages;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import uz.osoncode.zeebeorch.transport.adapter.BrokerLag;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.OutboundMessage;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.PublishReceipt;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** Appends to a Redis stream. Consumers delete what they confirmed, so a stream holds only unfinished messages. */
final class RedisProducer implements ProducerAdapter {

    private final RedisClient client;
    private volatile StatefulRedisConnection<String, byte[]> connection;

    RedisProducer(TransportSettings settings) {
        client = RedisSupport.client(settings);
    }

    @Override
    public String transport() {
        return RedisTransportFactory.TRANSPORT;
    }

    @Override
    public void ensureDestination(Destination destination) {
        try {
            connection().sync().xgroupCreate(XReadArgs.StreamOffset.from(destination.name(), "0"), destination.consumerGroup(), XGroupCreateArgs.Builder.mkstream());
        } catch (RedisBusyException e) {
            // the group exists
        } catch (RedisException e) {
            throw new TransportException("cannot create the Redis stream or its consumer group", e);
        }
    }

    @Override
    public CompletionStage<PublishReceipt> publish(Destination destination, OutboundMessage message) {
        try {
            // a new stream would have no consumer group, so nobody would read it
            return connection().async().xadd(destination.name(), XAddArgs.Builder.nomkstream(), RedisSupport.fields(message))
                    .handle((id, error) -> {
                        if (error != null) {
                            throw new TransportException("cannot add to the Redis stream", error);
                        }
                        if (id == null) {
                            throw new TransportException("the Redis stream does not exist");
                        }
                        return new PublishReceipt(id);
                    });
        } catch (RedisException e) {
            return CompletableFuture.failedFuture(new TransportException("cannot reach Redis", e));
        }
    }

    @Override
    public BrokerLag lag(Destination destination) {
        try {
            PendingMessages pending = connection().sync().xpending(destination.name(), destination.consumerGroup());
            return BrokerLag.of(Math.max(0, connection().sync().xlen(destination.name()) - pending.getCount()));
        } catch (RedisException e) {
            return BrokerLag.UNKNOWN;
        }
    }

    @Override
    public boolean healthy() {
        try {
            return "PONG".equals(connection().sync().ping());
        } catch (RedisException e) {
            return false;
        }
    }

    @Override
    public void close() {
        client.shutdown();
    }

    /** Connects on first use, so the orchestrator starts while Redis is down. Lettuce reconnects by itself later. */
    private StatefulRedisConnection<String, byte[]> connection() {
        if (connection == null) {
            synchronized (this) {
                if (connection == null) {
                    connection = client.connect(RedisSupport.CODEC);
                }
            }
        }
        return connection;
    }
}
