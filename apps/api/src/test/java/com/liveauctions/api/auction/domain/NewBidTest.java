package com.liveauctions.api.auction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class NewBidTest {

    @Test
    void stripsTheKeyAndKeepsTwoDecimals() {
        NewBid bid = new NewBid(new BigDecimal("150"), "  key-1  ");

        assertThat(bid.amount()).isEqualByComparingTo("150.00");
        assertThat(bid.amount().scale()).isEqualTo(2);
        assertThat(bid.idempotencyKey()).isEqualTo("key-1");
    }

    @Test
    void rejectsAZeroAmountOrMoreThanTwoDecimals() {
        assertThatThrownBy(() -> new NewBid(BigDecimal.ZERO, "key-1"))
                .extracting("field").isEqualTo("amount");
        assertThatThrownBy(() -> new NewBid(new BigDecimal("10.555"), "key-1"))
                .extracting("field").isEqualTo("amount");
    }

    @Test
    void acceptsTheMaximumAndRejectsOneCentMore() {
        assertThat(new NewBid(new BigDecimal("999999.99"), "key-1").amount()).isEqualByComparingTo("999999.99");
        assertThatThrownBy(() -> new NewBid(new BigDecimal("1000000.00"), "key-1"))
                .extracting("field").isEqualTo("amount");
    }

    /** A few bytes of JSON: writing the number out in full would keep a processor busy for seconds. */
    @Test
    void rejectsAHugeExponentAtOnce() {
        BigDecimal huge = new BigDecimal("1e10000000");

        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> assertThatThrownBy(() -> new NewBid(huge, "key-1"))
                .extracting("field").isEqualTo("amount"));
    }

    @Test
    void rejectsABlankOrTooLongKey() {
        assertThatThrownBy(() -> new NewBid(BigDecimal.TEN, "   "))
                .extracting("field").isEqualTo("idempotencyKey");
        assertThatThrownBy(() -> new NewBid(BigDecimal.TEN, "k".repeat(101)))
                .extracting("field").isEqualTo("idempotencyKey");
    }
}