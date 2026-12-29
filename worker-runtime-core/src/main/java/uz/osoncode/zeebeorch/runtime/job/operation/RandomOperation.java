package uz.osoncode.zeebeorch.runtime.job.operation;

import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.JobContext;

/** Gives random bytes that nobody can guess, for keys and ids. */
@Component
public class RandomOperation implements HostOperation {

    private static final int MAX_BYTES = 65_536;

    private final SecureRandom random = new SecureRandom();

    @Override
    public String name() {
        return "random";
    }

    @Override
    public Object run(JobContext context, JsonNode arguments) {
        int count = arguments.path("bytes").asInt(0);
        if (count < 0 || count > MAX_BYTES) {
            throw HostCallException.harmless("BadArguments", "between 0 and 65536 random bytes can be asked for at once");
        }
        byte[] bytes = new byte[count];
        random.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
