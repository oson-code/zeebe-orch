package uz.osoncode.zeebeorch.transport.activemq;

import jakarta.jms.BytesMessage;
import jakarta.jms.DeliveryMode;
import jakarta.jms.JMSException;
import jakarta.jms.MessageProducer;
import jakarta.jms.Session;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.apache.activemq.ActiveMQConnection;
import uz.osoncode.zeebeorch.transport.adapter.BrokerLag;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.OutboundMessage;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.PublishReceipt;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** Sends persistent messages and waits for ActiveMQ to store each one. */
final class ActiveMqProducer implements ProducerAdapter {

    private static final int MAX_PRIORITY = 9;

    private final TransportSettings settings;
    // JMS sessions are single-threaded
    private final ExecutorService sender = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("activemq-sender").daemon().factory());
    private ActiveMQConnection connection;
    private Session session;
    private MessageProducer producer;

    ActiveMqProducer(TransportSettings settings) {
        this.settings = settings;
    }

    @Override
    public String transport() {
        return ActiveMqTransportFactory.TRANSPORT;
    }

    /** ActiveMQ creates queues on first use, so this only checks that the broker answers. */
    @Override
    public void ensureDestination(Destination destination) {
        try {
            sender.submit(() -> {
                session().createQueue(destination.name());
                return null;
            }).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransportException("interrupted", e);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new TransportException("cannot reach ActiveMQ", e.getCause());
        }
    }

    @Override
    public CompletionStage<PublishReceipt> publish(Destination destination, OutboundMessage message) {
        return CompletableFuture.supplyAsync(() -> send(destination, message), sender);
    }

    /** ActiveMQ tells its backlog only through an optional plugin. The orchestrator counts the runs that no worker has claimed yet instead, which is all it needs: only its own messages are in these queues. */
    @Override
    public BrokerLag lag(Destination destination) {
        return BrokerLag.UNKNOWN;
    }

    @Override
    public boolean healthy() {
        try {
            return sender.submit(() -> session() != null && !connection.isTransportFailed()).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (java.util.concurrent.ExecutionException e) {
            return false;
        }
    }

    @Override
    public void close() {
        sender.execute(this::disconnect);
        sender.close();
    }

    private PublishReceipt send(Destination destination, OutboundMessage message) {
        try {
            Session current = session();
            BytesMessage outgoing = current.createBytesMessage();
            outgoing.writeBytes(message.body());
            for (Map.Entry<String, String> header : message.headers().entrySet()) {
                outgoing.setStringProperty(header.getKey(), header.getValue());
            }
            producer.send(current.createQueue(destination.name()), outgoing, DeliveryMode.PERSISTENT, Math.clamp(message.priority(), 0, MAX_PRIORITY), 0);
            return new PublishReceipt(outgoing.getJMSMessageID());
        } catch (JMSException e) {
            disconnect();
            throw new TransportException("cannot send to the ActiveMQ queue", e);
        }
    }

    private Session session() throws JMSException {
        if (connection != null && connection.isTransportFailed()) {
            disconnect();
        }
        if (session == null) {
            connection = ActiveMqSupport.connect(settings);
            session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
            producer = session.createProducer(null);
        }
        return session;
    }

    private void disconnect() {
        try {
            if (connection != null) {
                connection.close();
            }
        } catch (JMSException e) {
            // the connection is already broken
        } finally {
            connection = null;
            session = null;
            producer = null;
        }
    }
}
