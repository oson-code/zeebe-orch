package uz.osoncode.zeebeorch.runtime.egress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uz.osoncode.zeebeorch.runtime.exception.EgressRefusedException;

class EgressPolicyTest {

    private final EgressPolicy policy = new EgressPolicy(List.of("api.example.com", "*.trusted.org", "local.example.com:8443"));

    @ParameterizedTest
    @ValueSource(strings = {"https://api.example.com/x", "http://API.example.com/", "https://a.trusted.org", "https://a.b.trusted.org/", "https://local.example.com:8443/"})
    void shouldAllow_whenTheHostIsListed(String address) {
        assertThatCode(() -> policy.check(URI.create(address))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com/", "https://api.example.com.evil.org/", "https://trusted.org/", "https://eviltrusted.org/", "https://api.example.com:8443/", "https://local.example.com/",
            "ftp://api.example.com/", "file:///etc/passwd", "https://user@api.example.com/", "https://api.example.com@evil.org/", "https:api.example.com", "/relative"})
    void shouldRefuse_whenAnythingElseIsCalled(String address) {
        assertThatThrownBy(() -> policy.check(URI.create(address))).isInstanceOf(EgressRefusedException.class);
    }

    @Test
    void shouldRefuseEverything_whenNothingIsListed() {
        assertThatThrownBy(() -> new EgressPolicy(null).check(URI.create("https://example.com/"))).isInstanceOf(EgressRefusedException.class).hasMessageContaining("example.com");
    }
}
