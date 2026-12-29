package uz.osoncode.zeebeorch.zeebe.poll;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uz.osoncode.zeebeorch.zeebe.job.JobSink;
import uz.osoncode.zeebeorch.zeebe.job.JobSource;
import uz.osoncode.zeebeorch.zeebe.job.PollKey;
import uz.osoncode.zeebeorch.zeebe.job.PollSpec;

/**
 * Keeps one poller per job type for as long as something needs it.
 *
 * <p>Users are counted as a set of ids, not as a number: taking or giving back twice changes nothing, so the count
 * can neither leak nor drop below zero.
 */
public final class PollerManager implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(PollerManager.class);

    private record Entry(Poller poller, Set<String> users) {
    }

    private final Function<String, JobSource> sources;
    private final JobSink sink;
    private final PollerSettings settings;
    private final Map<PollKey, Entry> entries = new HashMap<>();
    private boolean closed;

    /** @param sources finds the job source of an environment. */
    public PollerManager(Function<String, JobSource> sources, JobSink sink, PollerSettings settings) {
        this.sources = sources;
        this.sink = sink;
        this.settings = settings;
    }

    /** Notes that a user needs jobs of a type, and starts the poller for the first one. */
    public synchronized void acquire(PollKey key, String user, PollSpec spec) {
        if (closed) {
            return;
        }
        Entry entry = entries.computeIfAbsent(key, k -> {
            log.info("starting to fetch jobs: environment={}, tenant={}, jobType={}", k.environment(), k.tenantId(), k.jobType());
            return new Entry(new Poller(k, spec, sources.apply(k.environment()), sink, settings), new HashSet<>());
        });
        entry.poller().use(spec);
        entry.users().add(user);
    }

    /** Notes that a user no longer needs jobs of a type, and stops the poller after the last one. */
    public synchronized void release(PollKey key, String user) {
        Entry entry = entries.get(key);
        if (entry == null) {
            return;
        }
        entry.users().remove(user);
        if (entry.users().isEmpty()) {
            log.info("stopping to fetch jobs: environment={}, tenant={}, jobType={}", key.environment(), key.tenantId(), key.jobType());
            entry.poller().stop();
            entries.remove(key);
        }
    }

    /** @return the users of a job type. */
    public synchronized Set<String> users(PollKey key) {
        Entry entry = entries.get(key);
        return entry == null ? Set.of() : Set.copyOf(entry.users());
    }

    /** @return job types being fetched. */
    public synchronized Set<PollKey> active() {
        return Set.copyOf(entries.keySet());
    }

    /** @return job types not fetched at the moment because too many jobs wait. */
    public synchronized Set<PollKey> paused() {
        Set<PollKey> paused = new HashSet<>();
        entries.forEach((key, entry) -> {
            if (entry.poller().paused()) {
                paused.add(key);
            }
        });
        return paused;
    }

    /** Stops every poller and waits until their last jobs are handed back. */
    @Override
    public void close() {
        List<Poller> pollers = new ArrayList<>();
        synchronized (this) {
            closed = true;
            entries.values().forEach(entry -> pollers.add(entry.poller()));
            entries.clear();
        }
        pollers.forEach(Poller::stop);
        try {
            for (Poller poller : pollers) {
                poller.awaitStop();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
