package uz.osoncode.zeebeorch.transport.kafka;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.DelayQueue;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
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
 * Reads a Kafka topic as a member of a consumer group. Handlers finish in any order, while Kafka stores only one
 * position per partition, so the position moves up to the first record that is not confirmed yet.
 */
final class KafkaConsumer implements ConsumerAdapter {

    private static final Logger log = LoggerFactory.getLogger(KafkaConsumer.class);
    private static final Duration POLL = Duration.ofMillis(100);
    private static final long RETRY_PAUSE_MILLIS = 1000;

    private final TransportSettings settings;
    private final OpenSubscriptions subscriptions = new OpenSubscriptions();

    KafkaConsumer(TransportSettings settings) {
        this.settings = settings;
    }

    @Override
    public String transport() {
        return KafkaTransportFactory.TRANSPORT;
    }

    @Override
    public Subscription subscribe(Destination destination, String consumerId, int concurrency, MessageHandler handler) {
        Reader reader = new Reader(destination, consumerId, concurrency, handler);
        reader.thread.start();
        return subscriptions.add(reader);
    }

    @Override
    public void close() {
        // each subscription owns its connection
        subscriptions.close();
    }

    private record Retry(ConsumerRecord<String, byte[]> item, long dueAt) implements java.util.concurrent.Delayed {
        @Override
        public long getDelay(java.util.concurrent.TimeUnit unit) {
            return unit.convert(dueAt - System.currentTimeMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        }

        @Override
        public int compareTo(java.util.concurrent.Delayed other) {
            return Long.compare(getDelay(java.util.concurrent.TimeUnit.MILLISECONDS), other.getDelay(java.util.concurrent.TimeUnit.MILLISECONDS));
        }
    }

    private final class Reader implements Subscription, ConsumerRebalanceListener {

        private final org.apache.kafka.clients.consumer.KafkaConsumer<String, byte[]> consumer;
        private final String topic;
        private final HandlerSlots slots;
        private final Deque<ConsumerRecord<String, byte[]>> waiting = new ArrayDeque<>();
        private final DelayQueue<Retry> retries = new DelayQueue<>();
        private final Map<TopicPartition, PartitionProgress> progress = new ConcurrentHashMap<>();
        private final Thread thread = Thread.ofPlatform().name("kafka-reader").daemon().unstarted(this::readUntilClosed);
        private volatile boolean closed;

        private Reader(Destination destination, String consumerId, int concurrency, MessageHandler handler) {
            topic = destination.name();
            slots = new HandlerSlots(handler, concurrency);
            consumer = new org.apache.kafka.clients.consumer.KafkaConsumer<>(KafkaSupport.config(settings, Map.of(
                    ConsumerConfig.GROUP_ID_CONFIG, destination.consumerGroup(),
                    ConsumerConfig.CLIENT_ID_CONFIG, consumerId,
                    ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                    ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                    ConsumerConfig.MAX_POLL_RECORDS_CONFIG, concurrency)), new StringDeserializer(), new ByteArrayDeserializer());
        }

        private void readUntilClosed() {
            consumer.subscribe(List.of(topic), this);
            while (!closed) {
                try {
                    readOnce();
                } catch (KafkaException e) {
                    log.warn("reading Kafka topic {} failed, trying again: {}", topic, e.toString());
                    pause();
                } catch (InterruptedException e) {
                    closed = true;
                }
            }
            slots.close();
            commit();
            consumer.close();
        }

        /** Some errors, such as a missing right, come back at once. */
        private void pause() {
            try {
                Thread.sleep(closed ? 0 : RETRY_PAUSE_MILLIS);
            } catch (InterruptedException e) {
                closed = true;
            }
        }

        private void readOnce() throws InterruptedException {
            // keeps polling while busy, or Kafka would take this member for dead
            if (waiting.isEmpty() && slots.free() > 0) {
                consumer.resume(consumer.paused());
            } else {
                consumer.pause(consumer.assignment());
            }
            for (ConsumerRecord<String, byte[]> item : consumer.poll(POLL)) {
                progress.computeIfAbsent(partition(item), p -> new PartitionProgress()).started(item.offset());
                waiting.add(item);
            }
            for (Retry retry = retries.poll(); retry != null; retry = retries.poll()) {
                waiting.addFirst(retry.item());
            }
            while (!waiting.isEmpty() && slots.acquire(0)) {
                start(waiting.poll());
            }
            commit();
        }

        private void start(ConsumerRecord<String, byte[]> item) {
            PartitionProgress partition = progress.get(partition(item));
            if (partition == null) {
                // the partition moved to another member, which gets the record
                slots.release();
                return;
            }
            slots.run(message(item), () -> partition.confirmed(item.offset()), () -> retries.add(new Retry(item, System.currentTimeMillis() + RETRY_PAUSE_MILLIS)));
        }

        private void commit() {
            Map<TopicPartition, OffsetAndMetadata> positions = new HashMap<>();
            progress.forEach((partition, done) -> done.takePosition().ifPresent(offset -> positions.put(partition, new OffsetAndMetadata(offset))));
            if (!positions.isEmpty()) {
                try {
                    consumer.commitSync(positions);
                } catch (KafkaException e) {
                    // the records come again, and their jobs refuse the second claim
                    log.warn("storing the position in Kafka topic {} failed: {}", topic, e.toString());
                }
            }
        }

        @Override
        public void onPartitionsRevoked(Collection<TopicPartition> partitions) {
            commit();
            forget(partitions);
        }

        @Override
        public void onPartitionsLost(Collection<TopicPartition> partitions) {
            forget(partitions);
        }

        @Override
        public void onPartitionsAssigned(Collection<TopicPartition> partitions) {
            // records arrive with the next poll
        }

        private void forget(Collection<TopicPartition> partitions) {
            partitions.forEach(progress::remove);
            waiting.removeIf(item -> partitions.contains(partition(item)));
            retries.removeIf(retry -> partitions.contains(partition(retry.item())));
        }

        private static TopicPartition partition(ConsumerRecord<String, byte[]> item) {
            return new TopicPartition(item.topic(), item.partition());
        }

        private static InboundMessage message(ConsumerRecord<String, byte[]> item) {
            Map<String, String> headers = new HashMap<>();
            item.headers().forEach(header -> headers.put(header.key(), new String(header.value(), StandardCharsets.UTF_8)));
            return new InboundMessage(item.value(), headers);
        }

        @Override
        public void close() {
            closed = true;
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
