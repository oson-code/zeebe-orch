package uz.osoncode.zeebeorch.zeebe.poll;

import java.time.Duration;

/**
 * Limits of every poller.
 *
 * @param highMark  waiting jobs at which fetching stops.
 * @param lowMark   waiting jobs at which fetching starts again.
 * @param batch     the most jobs per request.
 * @param idlePause how often a paused poller looks again.
 * @param maxPause  the longest wait after repeated errors.
 */
public record PollerSettings(int highMark, int lowMark, int batch, Duration idlePause, Duration maxPause) {
}
