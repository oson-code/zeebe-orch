package uz.osoncode.zeebeorch.transport.rabbitmq;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.ShutdownSignalException;
import java.io.IOException;
import java.util.HashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.TimeoutException;
import uz.osoncode.zeebeorch.transport.adapter.BrokerLag;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.OutboundMessage;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.PublishReceipt;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** Publishes to a durable queue through the default exchange, with publisher confirms. */
final class RabbitMqProducer implements ProducerAdapter {

    private static final int PERSISTENT = 2;

    private final TransportSettings settings;
    private final ConnectionFactory factory;
    private final ConcurrentNavigableMap<Long, Pending> unconfirmed = new ConcurrentSkipListMap<>();
    private Connection connection;
    private Channel publishing;

    private record Pending(String id, CompletableFuture<PublishReceipt> receipt) {
    }

    RabbitMqProducer(TransportSettings settings) {
        this.settings = settings;
        this.factory = RabbitMqSupport.connectionFactory(settings);
    }

    @Override
    public String transport() {
        return RabbitMqTransportFactory.TRANSPORT;
    }

    @Override
    public void ensureDestination(Destination destination) {
        // a refused declaration closes its channel, so it gets one of its own
        try (Channel channel = connection().createChannel()) {
            channel.queueDeclare(destination.name(), true, false, false, RabbitMqSupport.queueArguments(settings));
        } catch (IOException | TimeoutException | ShutdownSignalException e) {
            throw new TransportException("cannot declare the RabbitMQ queue", e);
        }
    }

    /** Channels are not thread-safe, and confirms are matched by the order of publishing. */
    @Override
    public synchronized CompletionStage<PublishReceipt> publish(Destination destination, OutboundMessage message) {
        CompletableFuture<PublishReceipt> receipt = new CompletableFuture<>();
        try {
            Channel channel = publishing();
            long number = channel.getNextPublishSeqNo();
            unconfirmed.put(number, new Pending(message.id(), receipt));
            AMQP.BasicProperties properties = new AMQP.BasicProperties.Builder().contentType("application/json").deliveryMode(PERSISTENT).messageId(message.id())
                    .priority(Math.clamp(message.priority(), 0, RabbitMqSupport.MAX_PRIORITY)).headers(new HashMap<>(message.headers())).build();
            // mandatory: a message for a missing queue comes back instead of vanishing
            channel.basicPublish("", destination.name(), true, properties, message.body());
        } catch (IOException | TimeoutException | ShutdownSignalException e) {
            unconfirmed.values().removeIf(pending -> pending.receipt() == receipt);
            receipt.completeExceptionally(new TransportException("cannot reach RabbitMQ", e));
        }
        return receipt;
    }

    @Override
    public BrokerLag lag(Destination destination) {
        try (Channel channel = connection().createChannel()) {
            return BrokerLag.of(channel.queueDeclarePassive(destination.name()).getMessageCount());
        } catch (IOException | TimeoutException | ShutdownSignalException e) {
            return BrokerLag.UNKNOWN;
        }
    }

    @Override
    public boolean healthy() {
        try (Channel channel = connection().createChannel()) {
            return channel.isOpen();
        } catch (IOException | TimeoutException | ShutdownSignalException e) {
            return false;
        }
    }

    @Override
    public synchronized void close() {
        if (connection != null) {
            connection.abort(5000);
        }
    }

    private synchronized Connection connection() throws IOException, TimeoutException {
        if (connection == null) {
            connection = factory.newConnection("zeebe-orch-producer");
        }
        return connection;
    }

    private Channel publishing() throws IOException, TimeoutException {
        if (publishing == null || !publishing.isOpen()) {
            failUnconfirmed("the connection was lost before RabbitMQ confirmed the message");
            Channel channel = connection().createChannel();
            channel.confirmSelect();
            channel.addReturnListener(returned -> failReturned(returned.getProperties().getMessageId()));
            channel.addConfirmListener((number, multiple) -> confirm(number, multiple, true), (number, multiple) -> confirm(number, multiple, false));
            channel.addShutdownListener(cause -> failUnconfirmed("the connection was lost before RabbitMQ confirmed the message"));
            publishing = channel;
        }
        return publishing;
    }

    private void confirm(long number, boolean multiple, boolean stored) {
        ConcurrentNavigableMap<Long, Pending> answered = multiple ? unconfirmed.headMap(number, true) : unconfirmed.subMap(number, true, number, true);
        answered.values().forEach(pending -> {
            if (stored) {
                pending.receipt().complete(new PublishReceipt(pending.id()));
            } else {
                pending.receipt().completeExceptionally(new TransportException("RabbitMQ refused the message"));
            }
        });
        answered.clear();
    }

    /** RabbitMQ returns a message just before it confirms it, so failing it here wins. */
    private void failReturned(String messageId) {
        unconfirmed.values().stream().filter(pending -> pending.id().equals(messageId))
                .forEach(pending -> pending.receipt().completeExceptionally(new TransportException("the RabbitMQ queue does not exist")));
    }

    private void failUnconfirmed(String reason) {
        unconfirmed.values().forEach(pending -> pending.receipt().completeExceptionally(new TransportException(reason)));
        unconfirmed.clear();
    }
}
