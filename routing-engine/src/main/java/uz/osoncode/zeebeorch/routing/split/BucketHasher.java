package uz.osoncode.zeebeorch.routing.split;

import uz.osoncode.zeebeorch.routing.model.RouteTarget;

/**
 * Maps a key to one of 10000 buckets. The function is part of the public contract: changing it would move running
 * process instances between versions.
 */
public final class BucketHasher {

    private BucketHasher() {
    }

    /**
     * @param key  the sticky key.
     * @param salt separates independent choices about the same key.
     * @return a bucket from 0 to 9999.
     */
    public static int bucket(long key, long salt) {
        return (int) Long.remainderUnsigned(hash(key, salt), RouteTarget.FULL_WEIGHT);
    }

    /** MurmurHash3's 64-bit finaliser: every input bit affects every output bit. */
    static long hash(long key, long salt) {
        long h = key ^ mix(salt);
        return mix(h);
    }

    private static long mix(long value) {
        long h = value;
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        return h;
    }
}
