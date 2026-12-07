package dev.leadlens.shared.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Only IP literals: InetAddress parses them without asking DNS, so the test needs no network. */
class AddressGuardTest {

    private final AddressGuard guard = AddressGuard.publicInternetOnly();

    @ParameterizedTest
    @ValueSource(
            strings = {
                "127.0.0.1",
                "127.1.2.3",
                "0.0.0.0",
                "10.0.0.1",
                "172.16.0.1",
                "172.31.255.255",
                "192.168.1.1",
                "169.254.169.254", // cloud metadata service
                "100.64.0.1", // carrier-grade NAT
                "224.0.0.1",
                "255.255.255.255",
                "::1",
                "::",
                "fe80::1",
                "fc00::1",
                "fd12:3456::1",
                "::ffff:127.0.0.1",
                "::ffff:10.0.0.1"
            })
    void isPublic_nonPublicAddress_returnsFalse(String literal) throws UnknownHostException {
        assertThat(AddressGuard.isPublic(InetAddress.getByName(literal))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"93.184.215.14", "8.8.8.8", "172.32.0.1", "100.128.0.1", "2a00:1450:4001:80b::200e"})
    void isPublic_publicAddress_returnsTrue(String literal) throws UnknownHostException {
        assertThat(AddressGuard.isPublic(InetAddress.getByName(literal))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://127.0.0.1:8000/api/jobs",
                "http://169.254.169.254/latest/meta-data/",
                "http://[::1]/",
                "http://10.1.2.3/",
                "http://localhost:5432/"
            })
    void check_internalTarget_throws(String url) {
        assertThatThrownBy(() -> guard.check(URI.create(url))).isInstanceOf(BlockedAddressException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"file:///etc/passwd", "ftp://93.184.215.14/", "gopher://93.184.215.14/"})
    void check_otherScheme_throws(String url) {
        assertThatThrownBy(() -> guard.check(URI.create(url))).isInstanceOf(BlockedAddressException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://93.184.215.14/impressum", "http://8.8.8.8/"})
    void check_publicTarget_passes(String url) {
        assertThatCode(() -> guard.check(URI.create(url))).doesNotThrowAnyException();
    }
}
