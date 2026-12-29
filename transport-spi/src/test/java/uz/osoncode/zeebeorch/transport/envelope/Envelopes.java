package uz.osoncode.zeebeorch.transport.envelope;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Sample envelopes for tests. */
public final class Envelopes {

    /** Above 2^53, where a JSON number would lose digits in JavaScript. */
    public static final long BIG_KEY = 9007199254740993L;

    private Envelopes() {
    }

    public static JobEnvelope active(UUID dispatchId) {
        return envelope(dispatchId, DeliveryMode.ACTIVE, "token");
    }

    public static JobEnvelope envelope(UUID dispatchId, DeliveryMode mode, String token) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("amount", 150);
        variables.put("note", null);
        Instant claimBy = Instant.parse("2026-12-29T10:00:00Z");
        JobDetails job = new JobDetails(JobKind.BPMN_ELEMENT, null, BIG_KEY + 1, null, "order", 5, 2, "charge", 6, 3, 7,
                List.of("vip"), "order-1", "default", null, List.of());
        return new JobEnvelope(JobEnvelope.SPEC_VERSION, mode, dispatchId, token, 4, 1, "local:9007199254740993", "local", "<default>",
                "charge-card", BIG_KEY, claimBy, new LeaseTerms(claimBy, 60, 10), job,
                "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01", null, Map.of("region", "eu"), variables);
    }
}
