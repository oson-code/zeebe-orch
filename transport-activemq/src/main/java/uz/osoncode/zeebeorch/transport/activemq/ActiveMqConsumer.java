package uz.osoncode.zeebeorch.transport.activemq;

import jakarta.jms.BytesMessage;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.Session;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.activemq.ActiveMQConnection;
import org.apache.activemq.ActiveMQSession;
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

/** Consumes a queue with one session per concurrent handler, because a JMS session belongs to one thread. */
final class ActiveMqConsumer implements ConsumerAdapter {

    private static final Logger log = LoggerFactory.getLogger(ActiveMqConsumer.class);
    private static final long RECEIVE_MILLIS = 1000;
    private static final long RETRY_PAUSE_MILLIS = 1000;

    private final TransportSettings settings;
    private final OpenSubscriptions subscriptions = new OpenSubscriptions();

    ActiveMqConsumer(TransportSettings settings) {
        this.settings = settings;
    }

    @Override
    public String transport() {
        return ActiveMqTransportFactory.TRANSPORT;
    }

    @Override
    public Subscription subscribe(Destination destination, String consumerId, int concurrency, MessageHandler handler) {
        return subscriptions.add(new Reader(destination, concurrency, handler));
    }

    @Override
    public void close() {
        // each subscription owns its connections
        subscriptions.close();
    }

    private final class Reader implements Subscription {

        private final Destination destination;
        private final MessageHandler handler;
        private final List<Thread> threads = new ArrayList<>();
        private volatile boolean closed;

        private Reader(Destination destination, int concurrency, MessageHandler handler) {
            this.destination = destination;
            this.handler = handler;
            for (int i = 0; i < concurrency; i++) {
                threads.add(Thread.ofPlatform().name("activemq-reader").daemon().start(this::readUntilClosed));
            }
        }

        private void readUntilClosed() {
            while (!closed) {
                try (ActiveMQConnection connection = ActiveMqSupport.connect(settings);
                     Session session = connection.createSession(false, ActiveMQSession.INDIVIDUAL_ACKNOWLEDGE);
                     MessageConsumer consumer = session.createConsumer(session.createQueue(destination.name()))) {
                    while (!closed) {
                        Message message = consumer.receive(RECEIVE_MILLIS);
                        if (message != null) {
                            handle((BytesMessage) message, session);
                        }
                    }
                } catch (JMSException e) {
                    log.warn("reading ActiveMQ queue {} failed, trying again: {}", destination.name(), e.toString());
                    pause();
                }
            }
        }

        private void handle(BytesMessage message, Session session) throws JMSException {
            boolean[] confirmed = new boolean[1];
            try {
                handler.handle(content(message), () -> {
                    acknowledge(message);
                    confirmed[0] = true;
                });
            } catch (Exception e) {
                log.warn("handling a message failed, confirmed={}: {}", confirmed[0], e.toString());
            }
            if (!confirmed[0]) {
                session.recover();
            }
        }

        private static void acknowledge(BytesMessage message) {
            try {
                message.acknowledge();
            } catch (JMSException e) {
                throw new TransportException("cannot confirm the message to ActiveMQ", e);
            }
        }

        private static InboundMessage content(BytesMessage message) throws JMSException {
            byte[] body = new byte[(int) message.getBodyLength()];
            message.readBytes(body);
            Map<String, String> headers = new HashMap<>();
            for (Object name : Collections.list(message.getPropertyNames())) {
                headers.put(name.toString(), message.getStringProperty(name.toString()));
            }
            return new InboundMessage(body, headers);
        }

        private void pause() {
            try {
                Thread.sleep(RETRY_PAUSE_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                closed = true;
            }
        }

        @Override
        public void close() {
            closed = true;
            for (Thread thread : threads) {
                try {
                    thread.join();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}
