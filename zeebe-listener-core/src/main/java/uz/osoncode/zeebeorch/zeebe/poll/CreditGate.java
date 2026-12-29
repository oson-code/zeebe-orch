package uz.osoncode.zeebeorch.zeebe.poll;

/**
 * Decides how many jobs to fetch. It stops at the high mark and starts again only at the low mark, so it does not
 * flutter around one number. Not thread-safe.
 */
final class CreditGate {

    private final int high;
    private final int low;
    private boolean paused;

    CreditGate(int high, int low) {
        if (low >= high || low < 0) {
            throw new IllegalArgumentException("the low mark must be below the high mark");
        }
        this.high = high;
        this.low = low;
    }

    /** @return how many more jobs fit, given how many wait already. */
    int credit(long backlog) {
        paused = paused ? backlog > low : backlog >= high;
        return paused ? 0 : (int) Math.max(0, high - backlog);
    }

    boolean paused() {
        return paused;
    }
}
