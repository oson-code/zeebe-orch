package uz.osoncode.zeebeorch.transport.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

class TransportRegistryTest {

    private record FakeFactory(String transport) implements TransportFactory {
        @Override
        public ProducerAdapter createProducer(TransportSettings settings) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ConsumerAdapter createConsumer(TransportSettings settings) {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void shouldReturnTheFactory_whenKeyIsKnown() {
        FakeFactory custom = new FakeFactory("custom");

        assertThat(new TransportRegistry(List.of(custom, new FakeFactory("other"))).get("custom")).isSameAs(custom);
    }

    @Test
    void shouldFailAtStartup_whenTwoFactoriesClaimOneKey() {
        assertThatIllegalStateException().isThrownBy(() -> new TransportRegistry(List.of(new FakeFactory("a"), new FakeFactory("a"))));
    }

    @Test
    void shouldNameTheAvailableTransports_whenKeyIsUnknown() {
        TransportRegistry registry = new TransportRegistry(List.of(new FakeFactory("kafka")));

        assertThatThrownBy(() -> registry.get("nats")).isInstanceOf(TransportException.class).hasMessageContaining("nats").hasMessageContaining("kafka");
    }

    @Test
    void shouldNeverPrintSettings_becauseTheyMayHoldPasswords() {
        assertThat(new TransportSettings("redis://user:secret@host", null).toString()).doesNotContain("secret");
    }
}
