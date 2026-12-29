package uz.osoncode.zeebeorch.zeebe.poll;

import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uz.osoncode.zeebeorch.ledger.model.OfferedJob;
import uz.osoncode.zeebeorch.zeebe.job.JobSink;
import uz.osoncode.zeebeorch.zeebe.job.JobSource;
import uz.osoncode.zeebeorch.zeebe.job.PollKey;
import uz.osoncode.zeebeorch.zeebe.job.PollSpec;

/** Fetches jobs of one type until stopped. */
final class Poller {

    private static final Logger log = LoggerFactory.getLogger(Poller.class);
    private static final Duration FIRST_PAUSE = Duration.ofMillis(250);
    /** Before a job that could not be stored is offered again, so a fault does not turn into a busy loop. */
    private static final Duration HAND_BACK_PAUSE = Duration.ofSeconds(1);

    private final PollKey key;
    private final JobSource source;
    private final JobSink sink;
    private final PollerSettings settings;
    private final CreditGate gate;
    private final Thread thread;
    private volatile PollSpec spec;
    private volatile boolean stopped;
    private volatile boolean streaming;
    private volatile boolean paused;
    private AutoCloseable stream;
    private Duration errorPause = FIRST_PAUSE;

    Poller(PollKey key, PollSpec spec, JobSource source, JobSink sink, PollerSettings settings) {
        this.key = key;
        this.spec = spec;
        this.source = source;
        this.sink = sink;
        this.settings = settings;
        this.gate = new CreditGate(settings.highMark(), settings.lowMark());
        this.thread = Thread.ofVirtual().name("poller").start(this::pollUntilStopped);
    }

    void use(PollSpec changed) {
        spec = changed;
    }

    boolean paused() {
        return paused;
    }

    /** Stops without waiting. A running request ends by itself, and jobs it still brings go back to Zeebe. */
    void stop() {
        stopped = true;
    }

    void awaitStop() throws InterruptedException {
        thread.join();
    }

    private void pollUntilStopped() {
        while (!stopped) {
            try {
                pollOnce();
                errorPause = FIRST_PAUSE;
            } catch (InterruptedException e) {
                stopped = true;
            } catch (RuntimeException e) {
                log.warn("fetching jobs failed, next try in {}: environment={}, jobType={}, error={}", errorPause, key.environment(), key.jobType(), e.toString());
                pauseAfterError();
            }
        }
        closeStream();
    }

    private void pollOnce() throws InterruptedException {
        int credit = gate.credit(sink.backlog(key));
        paused = gate.paused();
        if (credit == 0) {
            closeStream();
            Thread.sleep(settings.idlePause());
            return;
        }
        keepStream();
        List<OfferedJob> jobs = source.poll(key, spec, Math.min(credit, settings.batch()));
        jobs.forEach(this::pass);
    }

    private void pass(OfferedJob job) {
        if (stopped) {
            source.handBack(job, "no worker is available any more", Duration.ZERO);
            return;
        }
        try {
            sink.accept(key, job);
        } catch (RuntimeException e) {
            log.error("taking over job {} failed, giving it back", job.ref().jobKey(), e);
            source.handBack(job, "zeebe-orch could not take over the job", HAND_BACK_PAUSE);
        }
    }

    private void keepStream() {
        if (spec.stream() && !streaming) {
            streaming = true;
            stream = source.stream(key, spec, this::pass, () -> streaming = false);
        }
        if (!spec.stream()) {
            closeStream();
        }
    }

    private void closeStream() {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (Exception e) {
            log.debug("closing a job stream failed", e);
        }
        stream = null;
    }

    private void pauseAfterError() {
        try {
            Thread.sleep(errorPause);
        } catch (InterruptedException e) {
            stopped = true;
        }
        Duration doubled = errorPause.multipliedBy(2);
        errorPause = doubled.compareTo(settings.maxPause()) > 0 ? settings.maxPause() : doubled;
    }
}
