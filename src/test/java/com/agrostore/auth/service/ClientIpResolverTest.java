package com.agrostore.auth.service;

import com.agrostore.auth.config.RateLimitProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The spoofing fix (security review, known issue 2, point 1): forwarded headers are believed
 * only when the immediate peer is a configured trusted proxy. Everything the rate limiters do
 * rests on this, so it is tested on its own.
 */
class ClientIpResolverTest {

    private static final String SHOP_PEER = "203.0.113.9";
    private static final String FORGED = "1.2.3.4";

    private static ClientIpResolver resolver(String... trustedProxies) {
        return new ClientIpResolver(new RateLimitProperties(
                null, List.of(trustedProxies), null, null, null, null, null, null));
    }

    private static MockHttpServletRequest from(String peer) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/debt/lookup");
        request.setRemoteAddr(peer);
        return request;
    }

    @Nested
    @DisplayName("with the default empty allowlist (trust nothing)")
    class UntrustedPeer {

        @Test
        @DisplayName("a forged X-Forwarded-For does not change the identity: the socket address wins")
        void forgedForwardedForIsIgnored() {
            MockHttpServletRequest request = from(SHOP_PEER);
            request.addHeader("X-Forwarded-For", FORGED);

            assertThat(resolver().resolve(request)).isEqualTo(SHOP_PEER);
        }

        @Test
        @DisplayName("a forged CF-Connecting-IP does not change the identity either")
        void forgedCloudflareHeaderIsIgnored() {
            MockHttpServletRequest request = from(SHOP_PEER);
            request.addHeader("CF-Connecting-IP", FORGED);

            assertThat(resolver().resolve(request)).isEqualTo(SHOP_PEER);
        }

        @Test
        @DisplayName("every forged value an attacker rotates through maps to the same key")
        void rotatingHeadersCannotMintIdentities() {
            ClientIpResolver resolver = resolver();
            for (int i = 1; i <= 50; i++) {
                MockHttpServletRequest request = from(SHOP_PEER);
                request.addHeader("CF-Connecting-IP", "198.51.100." + i);
                request.addHeader("X-Forwarded-For", "198.51.100." + i + ", 10.0.0." + i);

                assertThat(resolver.resolve(request)).isEqualTo(SHOP_PEER);
            }
        }
    }

    @Nested
    @DisplayName("with an allowlist")
    class TrustedPeer {

        @Test
        @DisplayName("an exact entry makes CF-Connecting-IP authoritative")
        void exactEntry() {
            MockHttpServletRequest request = from("198.51.100.7");
            request.addHeader("CF-Connecting-IP", "100.64.3.9");

            assertThat(resolver("198.51.100.7").resolve(request)).isEqualTo("100.64.3.9");
        }

        @Test
        @DisplayName("a CIDR entry covers the whole proxy range, and X-Forwarded-For's left-most hop wins")
        void cidrEntry() {
            MockHttpServletRequest request = from("10.4.9.17");
            request.addHeader("X-Forwarded-For", "100.64.3.9, 10.4.9.17");

            assertThat(resolver("10.0.0.0/8").resolve(request)).isEqualTo("100.64.3.9");
        }

        @Test
        @DisplayName("a peer outside the CIDR is still untrusted")
        void peerOutsideTheRange() {
            MockHttpServletRequest request = from("11.4.9.17");
            request.addHeader("X-Forwarded-For", "100.64.3.9");

            assertThat(resolver("10.0.0.0/8").resolve(request)).isEqualTo("11.4.9.17");
        }

        @Test
        @DisplayName("a trusted proxy that sends garbage falls back to its own address")
        void garbageHeaderFromATrustedProxy() {
            MockHttpServletRequest request = from("10.4.9.17");
            request.addHeader("CF-Connecting-IP", "evil.example.com");

            assertThat(resolver("10.0.0.0/8").resolve(request)).isEqualTo("10.4.9.17");
        }

        @Test
        @DisplayName("an unparseable allowlist entry is dropped, not trusted")
        void invalidEntryIsDropped() {
            MockHttpServletRequest request = from(SHOP_PEER);
            request.addHeader("CF-Connecting-IP", FORGED);

            assertThat(resolver("not-an-ip").resolve(request)).isEqualTo(SHOP_PEER);
        }

        @Test
        @DisplayName("IPv6 entries work too")
        void ipv6Entry() {
            MockHttpServletRequest request = from("2400:cb00:1:2::5");
            request.addHeader("CF-Connecting-IP", "100.64.3.9");

            assertThat(resolver("2400:cb00::/32").resolve(request)).isEqualTo("100.64.3.9");
            assertThat(resolver("2400:cb00::/32").isTrustedProxy("203.0.113.9")).isFalse();
        }
    }

    @Test
    @DisplayName("a request with no peer address is charged to a single 'unknown' key")
    void noPeerAddress() {
        MockHttpServletRequest request = from(null);

        assertThat(resolver().resolve(request)).isEqualTo(ClientIpResolver.UNKNOWN_IP);
    }
}
