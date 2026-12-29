package uz.osoncode.zeebeorch.runtime.egress;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PublicAddressesTest {

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "224.0.0.1", "255.255.255.255", "198.18.0.1",
            "::1", "::", "fe80::1", "fc00::1", "fd12:3456::1", "ff02::1", "::ffff:10.0.0.1", "64:ff9b::a00:1", "2002:a00:1::", "2001:db8::1"})
    void shouldNotBePublic_whenTheAddressIsSpecial(String address) throws UnknownHostException {
        assertThat(PublicAddresses.isPublic(InetAddress.getByName(address))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.1.1.1", "172.15.0.1", "172.32.0.1", "100.128.0.1", "192.167.1.1", "2606:4700:4700::1111", "2a00:1450:4001::1"})
    void shouldBePublic_whenItIsOnTheInternet(String address) throws UnknownHostException {
        assertThat(PublicAddresses.isPublic(InetAddress.getByName(address))).isTrue();
    }

    /** Java turns the text "::ffff:10.0.0.1" into an IPv4 address, but a name server's answer can arrive as it is. */
    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "172.18.0.5", "169.254.169.254", "1.1.1.1"})
    void shouldNotBePublic_whenAnIpv4AddressIsWrappedInIpv6(String address) throws UnknownHostException {
        byte[] wrapped = new byte[16];
        wrapped[10] = (byte) 0xff;
        wrapped[11] = (byte) 0xff;
        System.arraycopy(InetAddress.getByName(address).getAddress(), 0, wrapped, 12, 4);

        assertThat(PublicAddresses.isPublic(Inet6Address.getByAddress("evil.example", wrapped, -1))).isFalse();
    }
}
