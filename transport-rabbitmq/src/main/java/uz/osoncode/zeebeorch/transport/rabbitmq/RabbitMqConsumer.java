package uz.osoncode.zeebeorch.transport.rabbitmq;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.Delivery;
import com.rabbitmq.client.ShutdownSignalException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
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
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** Consumes a queue with manual acknowledgement. RabbitMQ keeps unconfirmed messages and passes them on when a worker leaves. */
final class RabbitMqConsumer implements ConsumerAdapter {

    private static final Logger log = LoggerFactory.getLogger(RabbitMqConsumer.class);
    private static final long RETRY_PAUSE_MILLIS = 1000;

    private final ConnectionFactory factory;
    private final OpenSubscriptions subscriptions = new OpenSubscriptions();
    private Connection connection;

    RabbitMqConsumer(TransportSettings settings) {
        factory = RabbitMqSupport.connectionFactory(settings);
    }

    @Override
    public String transport() {
        return RabbitMqTransportFactory.TRANSPORT;
    }

    @Override
    public synchronized Subscription subscribe(Destination destination, String consumerId, int concurrency, MessageHandler handler) {
        try {
            connection = connection == null ? factory.newConnection("zeebe-orch-consumer") : connection;
            return subscriptions.add(new Reader(connection.createChannel(), destination, consumerId, concurrency, handler));
        } catch (IOException | TimeoutException | ShutdownSignalException e) {
            throw new TransportException("cannot subscribe to the RabbitMQ queue", e);
        }
    }

    @Override
    public synchronized void close() {
        subscriptions.close();
        if (connection != null) {
            connection.abort(5000);
        }
    }

    private static final class Reader implements Subscription {

        private static final long PATIENCE_MILLIS = 500;

        private final Channel channel;
        private final String queue;
        private final String consumerId;
        private final HandlerSlots slots;
        private final AtomicBoolean paused = new AtomicBoolean();
        private volatile boolean closed;

        private Reader(Channel channel, Destination destination, String consumerId, int concurrency, MessageHandler handler) throws IOException {
            this.channel = channel;
            this.queue = destination.name();
            this.consumerId = consumerId;
            this.slots = new HandlerSlots(handler, concurrency);
            channel.basicQos(concurrency);
            consume();
        }

        private void consume() throws IOException {
            channel.basicConsume(queue, false, consumerId, (tag, delivery) -> start(delivery), tag -> log.warn("RabbitMQ cancelled the subscription to {}", queue));
        }

        /** Runs on RabbitMQ's delivery thread. Confirmed jobs still hold a slot, so this waits for a free one. */
        private void start(Delivery delivery) {
            long number = delivery.getEnvelope().getDeliveryTag();
            if (closed || paused.get() || !acquire(PATIENCE_MILLIS)) {
                requeue(number);
                pauseWhileBusy();
                return;
            }
            slots.run(message(delivery), () -> confirm(number), () -> requeueLater(number));
        }

        private boolean acquire(long millis) {
            try {
                return slots.acquire(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        /** Gives messages that arrived already back, so that a worker with free time gets them, and goes on when there is time. */
        private void pauseWhileBusy() {
            if (closed || !paused.compareAndSet(false, true)) {
                return;
            }
            cancel();
            Thread.startVirtualThread(() -> {
                while (!closed && !acquire(PATIENCE_MILLIS)) {
                    log.trace("no time for more messages");
                }
                resume();
            });
        }

        private void resume() {
            if (closed) {
                return;
            }
            slots.release();
            paused.set(false);
            // the connection may be lost right now. RabbitMQ's client restores it, but not a subscription that was paused
            while (!reading()) {
                sleep();
            }
        }

        /** @return false when RabbitMQ cannot be reached at the moment. */
        private boolean reading() {
            synchronized (channel) {
                if (closed) {
                    return true;
                }
                try {
                    consume();
                    return true;
                } catch (IOException | ShutdownSignalException e) {
                    log.warn("cannot continue to read the RabbitMQ queue {}, trying again: {}", queue, e.toString());
                    return false;
                }
            }
        }

        private void sleep() {
            try {
                Thread.sleep(closed ? 0 : RETRY_PAUSE_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void cancel() {
            try {
                channel.basicCancel(consumerId);
            } catch (IOException | ShutdownSignalException e) {
                log.debug("the subscription to {} is gone already", queue);
            }
        }

        private void confirm(long number) {
            try {
                synchronized (channel) {
                    channel.basicAck(number, false);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void requeueLater(long number) {
            Thread.startVirtualThread(() -> {
                sleep();
                requeue(number);
            });
        }

        private void requeue(long number) {
            try {
                synchronized (channel) {
                    channel.basicNack(number, false, true);
                }
            } catch (IOException | ShutdownSignalException e) {
                // a closed channel gives its messages back by itself
                log.debug("message {} goes back with its channel", number);
            }
        }

        private static InboundMessage message(Delivery delivery) {
            Map<String, String> headers = new HashMap<>();
            if (delivery.getProperties().getHeaders() != null) {
                delivery.getProperties().getHeaders().forEach((name, value) -> headers.put(name, String.valueOf(value)));
            }
            return new InboundMessage(delivery.getBody(), headers);
        }

        @Override
        public void close() {
            closed = true;
            cancel();
            slots.close();
            try {
                channel.close();
            } catch (IOException | TimeoutException | ShutdownSignalException e) {
                log.debug("the channel is closed already");
            }
        }
    }
}
