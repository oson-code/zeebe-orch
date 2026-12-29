package uz.osoncode.zeebeorch.runtime.job;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;

/** What the code of a worker logs about one job. The names of the job are added by the logging context. */
public final class JobLog {

    private static final Logger log = LoggerFactory.getLogger("worker");

    private final Redactor redactor;
    private final int limit;
    private int used;

    /** @param limit how many characters one job may log. */
    public JobLog(Redactor redactor, int limit) {
        this.redactor = redactor;
        this.limit = limit;
    }

    /**
     * @param data more about it as JSON, or null.
     */
    public synchronized void write(Level level, String message, String data) {
        if (used > limit) {
            return;
        }
        used += message.length() + (data == null ? 0 : data.length());
        if (used > limit) {
            log.warn("the worker logs too much, the rest of this job is left out");
            return;
        }
        LoggingEventBuilder event = log.atLevel(level);
        if (data != null) {
            event.addKeyValue("data", redactor.clean(data));
        }
        // the text comes from the code of a worker, so braces in it mean nothing
        event.log("{}", redactor.clean(message));
    }
}
