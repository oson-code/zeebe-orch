package uz.osoncode.zeebeorch.transport.kafka;

import java.util.OptionalLong;
import java.util.TreeSet;

/** Which records of one partition are done. */
final class PartitionProgress {

    private final TreeSet<Long> open = new TreeSet<>();
    private long next = -1;
    private long stored = -1;

    synchronized void started(long offset) {
        open.add(offset);
        next = Math.max(next, offset + 1);
    }

    synchronized void confirmed(long offset) {
        open.remove(offset);
    }

    /** @return the position to store: the first record not confirmed yet. Empty when it has not moved. */
    synchronized OptionalLong takePosition() {
        long position = open.isEmpty() ? next : open.first();
        if (position <= stored) {
            return OptionalLong.empty();
        }
        stored = position;
        return OptionalLong.of(position);
    }
}
