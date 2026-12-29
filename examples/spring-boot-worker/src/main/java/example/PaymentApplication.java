package example;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.spring.ZeebeOrchWorker;

@SpringBootApplication
public class PaymentApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentApplication.class, args);
    }

    @Component
    static class Payments {

        @ZeebeOrchWorker("charge-card")
        Map<String, Object> charge(Job job) throws Exception {
            String receipt = job.once("charge", String.class, () -> "receipt-%s".formatted(job.idempotencyKey()));
            return Map.of("receipt", receipt);
        }
    }
}
