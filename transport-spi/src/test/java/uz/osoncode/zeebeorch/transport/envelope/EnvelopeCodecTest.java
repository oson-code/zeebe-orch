package uz.osoncode.zeebeorch.transport.envelope;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.transport.adapter.OutboundMessage;
import uz.osoncode.zeebeorch.transport.exception.EnvelopeFormatException;

class EnvelopeCodecTest {

    private final EnvelopeCodec codec = new EnvelopeCodec();
    private final JobEnvelope envelope = Envelopes.active(UUID.randomUUID());

    @Test
    void shouldRestoreTheSameEnvelope_whenDecodingWhatItEncoded() {
        assertThat(codec.decode(codec.encode(envelope).body())).isEqualTo(envelope);
    }

    @Test
    void shouldWriteKeysAsStrings_soJavaScriptKeepsEveryDigit() {
        assertThat(codec.toJson(envelope)).contains("\"jobKey\":\"9007199254740993\"", "\"processInstanceKey\":\"9007199254740994\"");
    }

    @Test
    void shouldRepeatIdsAndTraceContextAsBrokerHeaders() {
        OutboundMessage message = codec.encode(envelope);

        assertThat(message.id()).isEqualTo(envelope.dispatchId().toString());
        assertThat(message.priority()).isEqualTo(7);
        assertThat(message.headers())
                .containsEntry("traceparent", envelope.traceparent())
                .containsEntry("zo-mode", "ACTIVE")
                .doesNotContainKey("tracestate");
    }

    @Test
    void shouldIgnoreUnknownFields_whenANewerOrchestratorAddsThem() {
        String newer = codec.toJson(envelope).replaceFirst("\\{", "{\"addedLater\":1,");

        assertThat(codec.decode(newer.getBytes(StandardCharsets.UTF_8))).isEqualTo(envelope);
    }

    @Test
    void shouldThrowFormatException_whenBodyIsNotAnEnvelope() {
        assertThatThrownBy(() -> codec.decode("oops".getBytes(StandardCharsets.UTF_8))).isInstanceOf(EnvelopeFormatException.class);
    }

    @Test
    void shouldRefuseAShadowCopyWithALeaseToken() {
        assertThatIllegalArgumentException().isThrownBy(() -> Envelopes.envelope(UUID.randomUUID(), DeliveryMode.SHADOW, "token"));
        assertThatIllegalArgumentException().isThrownBy(() -> Envelopes.envelope(UUID.randomUUID(), DeliveryMode.ACTIVE, null));
    }

    @Test
    void shouldHideTokenAndVariables_whenLogged() {
        assertThat(envelope.toString()).doesNotContain("token", "150", "amount");
    }
}
