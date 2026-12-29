package example;

import java.util.Map;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.client.ZeebeOrch;

/** Serves the job type {@code charge-card}. */
public final class PaymentWorker {

    private PaymentWorker() {
    }

    public static void main(String[] args) throws InterruptedException {
        ZeebeOrch orch = ZeebeOrch.builder()
                .url(System.getenv("ZEEBE_ORCH_URL"))
                .token(System.getenv("ZEEBE_ORCH_TOKEN"))
                .broker("redis", System.getenv("REDIS_URI"))
                .build();
        // finishes running jobs when the program is stopped
        Runtime.getRuntime().addShutdownHook(new Thread(orch::close));

        orch.worker("charge-card").concurrency(4).handler(PaymentWorker::charge).open();
        Thread.currentThread().join();
    }

    private static Answer charge(Job job) throws Exception {
        long amount = job.variable("amount", Long.class);
        // done once, even when the job is run again. The bank gets the same key every time
        String receipt = job.once("charge", String.class, () -> chargeCard(job.idempotencyKey(), amount));
        return Answer.complete(Map.of("receipt", receipt));
    }

    private static String chargeCard(String idempotencyKey, long amount) {
        return "receipt-%s-%d".formatted(idempotencyKey, amount);
    }
}
