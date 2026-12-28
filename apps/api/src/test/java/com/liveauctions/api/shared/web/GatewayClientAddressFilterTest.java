package com.liveauctions.api.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** GPW-200, criterion 7 of GPW-199: only the API Gateway can say who the client is. */
class GatewayClientAddressFilterTest {

    private static final String SECRET = "test-gateway-secret";
    private static final String CONNECTION = "10.0.0.5";
    private static final String CLIENT = "203.0.113.7";

    /** The remote address that the rest of the API sees, for these headers. */
    private static String seenAddress(String configuredSecret, String sentSecret, String sentAddress)
            throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr(CONNECTION);
        if (sentSecret != null) {
            request.addHeader("X-Origin-Verify", sentSecret);
        }
        if (sentAddress != null) {
            request.addHeader("X-Client-Ip", sentAddress);
        }
        MockFilterChain chain = new MockFilterChain();
        new GatewayClientAddressFilter(configuredSecret).doFilter(request, new MockHttpServletResponse(), chain);
        return chain.getRequest().getRemoteAddr();
    }

    @Test
    void usesTheAddressOfTheGatewayWhenTheSecretIsRight() throws Exception {
        assertThat(seenAddress(SECRET, SECRET, CLIENT)).isEqualTo(CLIENT);
    }

    @Test
    void ignoresAnAddressSentWithoutTheSecretOrWithAWrongOne() throws Exception {
        assertThat(seenAddress(SECRET, null, CLIENT)).isEqualTo(CONNECTION);
        assertThat(seenAddress(SECRET, "guess", CLIENT)).isEqualTo(CONNECTION);
        assertThat(seenAddress(SECRET, "", CLIENT)).isEqualTo(CONNECTION);
    }

    /** Without a gateway the secret is empty, and an empty header must not match it. */
    @Test
    void ignoresTheHeadersWhenNoSecretIsConfigured() throws Exception {
        assertThat(seenAddress("", "", CLIENT)).isEqualTo(CONNECTION);
        assertThat(seenAddress("", SECRET, CLIENT)).isEqualTo(CONNECTION);
    }

    @Test
    void keepsTheConnectionWhenTheGatewaySendsNoAddress() throws Exception {
        assertThat(seenAddress(SECRET, SECRET, null)).isEqualTo(CONNECTION);
        assertThat(seenAddress(SECRET, SECRET, " ")).isEqualTo(CONNECTION);
    }
}
