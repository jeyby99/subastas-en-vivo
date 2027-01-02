package com.liveauctions.api.auction.adapter.in.soap;

import static org.assertj.core.api.Assertions.assertThat;

import com.liveauctions.api.auction.adapter.in.soap.contract.Outcome;
import com.liveauctions.api.auction.adapter.in.soap.contract.PaymentStatus;
import com.liveauctions.api.auction.adapter.in.soap.contract.Status;
import com.liveauctions.api.auction.domain.AuctionOutcome;
import com.liveauctions.api.auction.domain.AuctionStatus;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.ws.context.DefaultMessageContext;
import org.springframework.ws.soap.saaj.SaajSoapMessageFactory;

/** GPW-158: what the tests over HTTP cannot cause. */
@ExtendWith(OutputCaptureExtension.class)
class SoapFaultsTest {

    @Test
    void anUnexpectedErrorIsAServerFaultWithoutDetailsAndGoesToTheLog(CapturedOutput output) throws Exception {
        SaajSoapMessageFactory messages = new SaajSoapMessageFactory();
        messages.afterPropertiesSet();
        DefaultMessageContext context = new DefaultMessageContext(messages);

        boolean resolved = new SoapFaults().resolveException(context, null, new IllegalStateException("db-host:5432"));

        ByteArrayOutputStream answer = new ByteArrayOutputStream();
        context.getResponse().writeTo(answer);
        assertThat(resolved).isTrue();
        assertThat(answer.toString(StandardCharsets.UTF_8)).contains(":Server</faultcode>", "INTERNAL_ERROR")
                .doesNotContain("db-host");
        assertThat(output).contains("Unexpected error in a SOAP request", "db-host:5432");
    }

    /** A new value of the domain must reach the contract, or the partners get a Server fault. */
    @Test
    void theContractHasEveryValueOfTheDomain() {
        assertThat(names(Status.values())).isEqualTo(names(AuctionStatus.values()));
        assertThat(names(Outcome.values())).isEqualTo(names(AuctionOutcome.values()));
        assertThat(names(PaymentStatus.values()))
                .isEqualTo(names(com.liveauctions.api.payment.domain.PaymentStatus.values()));
    }

    private static String names(Object[] values) {
        return Arrays.toString(values);
    }
}
