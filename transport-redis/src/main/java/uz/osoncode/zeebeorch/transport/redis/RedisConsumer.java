package uz.osoncode.zeebeorch.transport.redis;

import io.lettuce.core.Consumer;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisException;
import io.lettuce.core.StreamMessage;
import io.lettuce.core.XAutoClaimArgs;
import io.lettuce.core.XReadArgs;
import io.lettuce.core.api.StatefulRedisConnection;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uz.osoncode.zeebeorch.transport.adapter.ConsumerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.HandlerSlots;
import uz.osoncode.zeebeorch.transport.adapter.InboundMessage;
import uz.osoncode.zeebeorch.transport.adapter.MessageHandler;
import uz.osoncode.zeebeorch.transport.adapter.OpenSubscriptions;
import uz.osoncode.zeebeorch.transport.adapter.Subscription;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/**
 * Reads a Redis stream as a member of a consumer group. Entries that no one confirmed for a while, because a worker
 * failed or died, are taken over by any member.
 *
 * <p>Option {@code redelivery-ms}: how long an entry may stay unconfirmed, 30000 by default. A handler confirms as
 * soon as it has claimed the job, so this does not limit how long a job runs.
 */
final class RedisConsumer implements ConsumerAdapter {

    private static final Logger log = LoggerFactory.getLogger(RedisConsumer.class);
    private static final Duration BLOCK = Duration.ofSeconds(1);
    private static final long RETRY_PAUSE_MILLIS = 1000;

    private final RedisClient client;
    private final Duration redelivery;
    private final OpenSubscriptions subscriptions = new OpenSubscriptions();

    RedisConsumer(TransportSettings settings) {
        client = RedisSupport.client(settings);
        redelivery = Duration.ofMillis(Long.parseLong(settings.option("redelivery-ms", "30000")));
    }

    @Override
    public String transport() {
        return RedisTransportFactory.TRANSPORT;
    }

    @Override
    public Subscription subscribe(Destination destination, String consumerId, int concurrency, MessageHandler handler) {
        Reader reader = new Reader(destination, consumerId, new HandlerSlots(handler, concurrency));
        reader.thread.start();
        return subscriptions.add(reader);
    }

    @Override
    public void close() {
        subscriptions.close();
        client.shutdown();
    }

    private final class Reader implements Subscription {

        private final Destination destination;
        private final Consumer<String> member;
        private final HandlerSlots slots;
        private final Set<String> running = ConcurrentHashMap.newKeySet();
        private final Thread thread = Thread.ofVirtual().name("redis-reader").unstarted(this::readUntilClosed);
        private volatile boolean closed;
        private long nextTakeover;
        private StatefulRedisConnection<String, byte[]> reading;
        /** Blocking reads would hold up confirmations on a shared connection. */
        private StatefulRedisConnection<String, byte[]> confirming;

        private Reader(Destination destination, String consumerId, HandlerSlots slots) {
            this.destination = destination;
            this.member = Consumer.from(destination.consumerGroup(), consumerId);
            this.slots = slots;
        }

        private void readUntilClosed() {
            while (!closed) {
                try {
                    reading = reading == null ? client.connect(RedisSupport.CODEC) : reading;
                    confirming = confirming == null ? client.connect(RedisSupport.CODEC) : confirming;
                    readOnce();
                } catch (RedisException e) {
                    log.warn("reading Redis stream {} failed, trying again: {}", destination.name(), e.toString());
                    pause();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }

        private void readOnce() throws InterruptedException {
            if (!slots.acquire(BLOCK.toMillis())) {
                return;
            }
            boolean used = false;
            try {
                List<StreamMessage<String, byte[]>> messages = next();
                if (!messages.isEmpty() && running.add(messages.getFirst().getId())) {
                    used = true;
                    start(messages.getFirst());
                }
            } finally {
                if (!used) {
                    slots.release();
                }
            }
        }

        /** One entry at a time, so entries wait in Redis for a free worker and not behind a busy one. */
        private List<StreamMessage<String, byte[]>> next() {
            if (System.currentTimeMillis() >= nextTakeover) {
                List<StreamMessage<String, byte[]>> abandoned = reading.sync()
                        .xautoclaim(destination.name(), XAutoClaimArgs.Builder.xautoclaim(member, redelivery, "0-0").count(1)).getMessages();
                if (!abandoned.isEmpty()) {
                    return abandoned;
                }
                nextTakeover = System.currentTimeMillis() + Math.min(redelivery.toMillis(), 5000);
            }
            return reading.sync().xreadgroup(member, XReadArgs.Builder.block(BLOCK).count(1), XReadArgs.StreamOffset.lastConsumed(destination.name()));
        }

        private void start(StreamMessage<String, byte[]> message) {
            slots.run(RedisSupport.message(message.getBody()), () -> {
                confirming.sync().xack(destination.name(), member.getGroup(), message.getId());
                confirming.sync().xdel(destination.name(), message.getId());
                running.remove(message.getId());
            }, () -> running.remove(message.getId()));
        }

        private void pause() {
            try {
                Thread.sleep(RETRY_PAUSE_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void close() {
            closed = true;
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            slots.close();
            // running handlers were still confirming
            Stream.of(reading, confirming).filter(Objects::nonNull).forEach(StatefulRedisConnection::close);
        }
    }
}
