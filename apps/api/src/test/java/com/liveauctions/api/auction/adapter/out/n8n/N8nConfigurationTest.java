package com.liveauctions.api.auction.adapter.out.n8n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.auction.application.port.out.ClosingNotices;
import com.liveauctions.api.user.application.port.in.CurrentUserUseCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** GPW-154, criterion 8 and the contract: which values turn the notices on, off, or stop the start. */
class N8nConfigurationTest {

    private static final String WEBHOOK = "http://n8n:5678/webhook/auction-closed";

    private final CurrentUserUseCase accounts = id -> {
        throw new UnsupportedOperationException();
    };

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void withoutTheAddressNobodyIsCalled(String address) {
        assertThat(N8nConfiguration.noticesFor(address, "", accounts)).isSameAs(ClosingNotices.NONE);
        assertThat(N8nConfiguration.noticesFor(address, "a-token", accounts)).isSameAs(ClosingNotices.NONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void theAddressWithoutItsTokenStopsTheStart(String token) {
        assertThatThrownBy(() -> N8nConfiguration.noticesFor(WEBHOOK, token, accounts))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_N8N_WEBHOOK_TOKEN");
    }

    @ParameterizedTest
    @ValueSource(strings = {"n8n:5678/webhook/auction-closed", "ftp://n8n/webhook", "http://", "http://n8n /webhook"})
    void anAddressThatIsNotHttpStopsTheStart(String address) {
        assertThatThrownBy(() -> N8nConfiguration.noticesFor(address, "a-token", accounts))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_N8N_WEBHOOK_URL");
    }

    @Test
    void theAddressWithItsTokenTurnsTheNoticesOn() throws Exception {
        ClosingNotices notices = N8nConfiguration.noticesFor(WEBHOOK, "a-token", accounts);

        assertThat(notices).isInstanceOf(N8nClosingNotices.class);
        ((N8nClosingNotices) notices).destroy();
    }
}
