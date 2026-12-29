package uz.osoncode.zeebeorch.runtime.host;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.MessageFormat;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.api.runtime.Program;
import uz.osoncode.zeebeorch.client.JobWorker;
import uz.osoncode.zeebeorch.client.ZeebeOrch;
import uz.osoncode.zeebeorch.runtime.config.RuntimeProperties;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;
import uz.osoncode.zeebeorch.runtime.job.VersionRunner;
import uz.osoncode.zeebeorch.runtime.orchestrator.client.RuntimeApiClient;
import uz.osoncode.zeebeorch.runtime.sandbox.Sandbox;
import uz.osoncode.zeebeorch.runtime.sandbox.SandboxFactory;

/** Brings a version to life: fetches its code, prepares it and starts to take jobs. */
@Component
@RequiredArgsConstructor
public class VersionStarter {

    private final RuntimeApiClient orchestrator;
    private final SandboxFactory sandboxes;
    private final ZeebeOrch client;
    private final VersionRunner.RunnerTools tools;
    private final RuntimeProperties properties;

    /**
     * @throws BrokenProgramException           when the code cannot run, or its jobs cannot be fetched here.
     * @throws OrchestratorUnavailableException when the code cannot be fetched.
     */
    public HostedVersion start(Assignment assignment) {
        requireBroker(assignment.transport());
        Program program = orchestrator.program(assignment.versionId());
        requireIntact(program);
        Sandbox sandbox = sandboxes.open(assignment, program);
        VersionRunner runner = new VersionRunner(assignment, sandbox, program.secrets(), tools);
        JobWorker worker = client.worker(assignment.jobType()).managedVersion(assignment.versionId()).concurrency(assignment.limits().concurrency()).handler(runner).open();
        return new HostedVersion(assignment, sandbox, worker);
    }

    private void requireBroker(String transport) {
        if (!properties.brokers().containsKey(transport)) {
            throw new BrokenProgramException(MessageFormat.format("its jobs come through {0}, but this runtime has no address for it", transport));
        }
    }

    private static void requireIntact(Program program) {
        try {
            if (!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(program.artifact())).equals(program.sha256())) {
                throw new BrokenProgramException("the code does not match its checksum");
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java runtime has SHA-256", e);
        }
    }
}
