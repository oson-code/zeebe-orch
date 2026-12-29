package uz.osoncode.zeebeorch.runtime.egress;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/** Tells addresses of the internet from those inside a network, which UI-authored code must not reach. */
public final class PublicAddresses {

    private static final int IPV4_BYTES = 4;
    private static final int IPV6_BYTES = 16;
    // not a block below, because Java turns this notation into a plain IPv4 address
    private static final byte[] MAPPED_PREFIX = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xff, (byte) 0xff};

    private PublicAddresses() {
    }

    /** One block of addresses. */
    private record Block(byte[] start, int bits) {

        static Block of(String text) {
            String[] parts = text.split("/");
            try {
                return new Block(InetAddress.getByName(parts[0]).getAddress(), Integer.parseInt(parts[1]));
            } catch (UnknownHostException e) {
                throw new IllegalStateException(e);
            }
        }

        boolean contains(byte[] address) {
            if (address.length != start.length) {
                return false;
            }
            for (int bit = 0; bit < bits; bit++) {
                int mask = 0x80 >> (bit % Byte.SIZE);
                if ((address[bit / Byte.SIZE] & mask) != (start[bit / Byte.SIZE] & mask)) {
                    return false;
                }
            }
            return true;
        }
    }

    /** From IANA's registries of special-purpose addresses. */
    private static final List<Block> NOT_PUBLIC = Stream.of(
            "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24", "192.88.99.0/24", "192.168.0.0/16",
            "198.18.0.0/15", "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/3",
            // these embed IPv4 addresses, which could be private ones
            "::/96", "64:ff9b::/96", "64:ff9b:1::/48", "2001::/23", "2002::/16",
            "100::/64", "2001:db8::/32", "3fff::/20", "5f00::/16", "fc00::/7", "fe80::/10", "fec0::/10", "ff00::/8").map(Block::of).toList();

    public static boolean isPublic(InetAddress address) {
        byte[] bytes = address.getAddress();
        return !isMapped(bytes) && NOT_PUBLIC.stream().noneMatch(block -> block.contains(bytes)) && (bytes.length == IPV4_BYTES || !address.isAnyLocalAddress());
    }

    /** An IPv4 address written as {@code ::ffff:a.b.c.d}. A name server can send one, and connecting to it reaches the IPv4 address. */
    private static boolean isMapped(byte[] address) {
        return address.length == IPV6_BYTES && Arrays.equals(address, 0, MAPPED_PREFIX.length, MAPPED_PREFIX, 0, MAPPED_PREFIX.length);
    }
}
