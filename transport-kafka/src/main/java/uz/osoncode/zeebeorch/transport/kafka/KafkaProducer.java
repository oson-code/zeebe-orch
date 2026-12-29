package uz.osoncode.zeebeorch.transport.kafka;

import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.ListOffsetsResult.ListOffsetsResultInfo;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.TopicExistsException;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import uz.osoncode.zeebeorch.transport.adapter.BrokerLag;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.OutboundMessage;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.PublishReceipt;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/**
 * Writes to a Kafka topic with idempotence and {@code acks=all}.
 *
 * <p>Options: {@code partitions} (12 by default) and {@code replication-factor} (the broker's default) of new topics.
 * A group has at most as many busy members as the topic has partitions.
 */
final class KafkaProducer implements ProducerAdapter {

    private static final long ADMIN_TIMEOUT_SECONDS = 10;

    private final TransportSettings settings;
    private final Admin admin;
    private volatile org.apache.kafka.clients.producer.KafkaProducer<String, byte[]> producer;

    KafkaProducer(TransportSettings settings) {
        this.settings = settings;
        this.admin = Admin.create(KafkaSupport.config(settings, Map.of("request.timeout.ms", 5000, "default.api.timeout.ms", 8000)));
    }

    @Override
    public String transport() {
        return KafkaTransportFactory.TRANSPORT;
    }

    @Override
    public void ensureDestination(Destination destination) {
        Optional<Integer> partitions = Optional.of(Integer.parseInt(settings.option("partitions", "12")));
        Optional<Short> replication = Optional.ofNullable(settings.options().get("replication-factor")).map(Short::parseShort);
        try {
            await(admin.createTopics(List.of(new NewTopic(destination.name(), partitions, replication))).all());
        } catch (TransportException e) {
            if (!(e.getCause() instanceof TopicExistsException)) {
                throw e;
            }
        }
    }

    @Override
    public CompletionStage<PublishReceipt> publish(Destination destination, OutboundMessage message) {
        ProducerRecord<String, byte[]> item = new ProducerRecord<>(destination.name(), message.id(), message.body());
        message.headers().forEach((name, value) -> item.headers().add(name, value.getBytes(StandardCharsets.UTF_8)));
        CompletableFuture<PublishReceipt> receipt = new CompletableFuture<>();
        try {
            producer().send(item, (stored, error) -> {
                if (error != null) {
                    receipt.completeExceptionally(new TransportException("cannot write to the Kafka topic", error));
                } else {
                    receipt.complete(new PublishReceipt(MessageFormat.format("{0}/{1}", String.valueOf(stored.partition()), String.valueOf(stored.offset()))));
                }
            });
        } catch (KafkaException e) {
            receipt.completeExceptionally(new TransportException("cannot reach Kafka", e));
        }
        return receipt;
    }

    @Override
    public BrokerLag lag(Destination destination) {
        try {
            TopicDescription topic = await(admin.describeTopics(List.of(destination.name())).allTopicNames()).get(destination.name());
            Map<TopicPartition, OffsetSpec> ends = topic.partitions().stream().collect(Collectors.toMap(p -> new TopicPartition(destination.name(), p.partition()), p -> OffsetSpec.latest()));
            Map<TopicPartition, ListOffsetsResultInfo> last = await(admin.listOffsets(ends).all());
            Map<TopicPartition, OffsetAndMetadata> confirmed = await(admin.listConsumerGroupOffsets(destination.consumerGroup()).partitionsToOffsetAndMetadata());
            return BrokerLag.of(last.entrySet().stream().mapToLong(entry -> entry.getValue().offset() - offset(confirmed.get(entry.getKey()))).sum());
        } catch (TransportException e) {
            return BrokerLag.UNKNOWN;
        }
    }

    @Override
    public boolean healthy() {
        try {
            return !await(admin.describeCluster().nodes()).isEmpty();
        } catch (TransportException e) {
            return false;
        }
    }

    @Override
    public void close() {
        if (producer != null) {
            producer.close(Duration.ofSeconds(5));
        }
        admin.close(Duration.ofSeconds(5));
    }

    private static long offset(OffsetAndMetadata confirmed) {
        return confirmed == null ? 0 : confirmed.offset();
    }

    private synchronized org.apache.kafka.clients.producer.KafkaProducer<String, byte[]> producer() {
        if (producer == null) {
            producer = new org.apache.kafka.clients.producer.KafkaProducer<>(KafkaSupport.config(settings, Map.of(
                    ProducerConfig.ACKS_CONFIG, "all",
                    ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true,
                    ProducerConfig.MAX_BLOCK_MS_CONFIG, 10_000,
                    ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 10_000,
                    ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 20_000)), new StringSerializer(), new ByteArraySerializer());
        }
        return producer;
    }

    private static <T> T await(KafkaFuture<T> future) {
        try {
            return future.get(ADMIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw new TransportException("Kafka refused the request", e.getCause());
        } catch (TimeoutException e) {
            throw new TransportException("Kafka did not answer in time", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransportException("interrupted", e);
        }
    }
}
