package com.liveauctions.api.auction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Plain JUnit tests: no Spring, no database, they run in milliseconds. */
class NewAuctionTest {

    private static final Instant NOW = Instant.parse("2026-12-03T15:00:00Z");

    private static NewAuction auction(String title, String price, Instant closesAt, String imageUrl) {
        return new NewAuction(title, "A description", Category.CAMERAS,
                price == null ? null : new BigDecimal(price), closesAt, imageUrl);
    }

    @Test
    void stripsTheTitleAndKeepsTwoDecimalsInThePrice() {
        NewAuction auction = auction("  Vintage camera  ", "120", NOW.plusSeconds(3600), null);

        assertThat(auction.title()).isEqualTo("Vintage camera");
        assertThat(auction.startingPrice()).isEqualByComparingTo("120.00");
        assertThat(auction.startingPrice().scale()).isEqualTo(2);
    }

    @Test
    void rejectsATitleShorterThanThreeCharactersEvenWithSpaces() {
        assertThatThrownBy(() -> auction("   ab   ", "120", NOW, null))
                .isInstanceOf(InvalidAuctionException.class)
                .extracting("field").isEqualTo("title");
    }

    @Test
    void rejectsAPriceBelowOneOrWithMoreThanTwoDecimals() {
        assertThatThrownBy(() -> auction("Vintage camera", "0.99", NOW, null))
                .extracting("field").isEqualTo("startingPrice");
        assertThatThrownBy(() -> auction("Vintage camera", "10.555", NOW, null))
                .extracting("field").isEqualTo("startingPrice");
        assertThatThrownBy(() -> auction("Vintage camera", null, NOW, null))
                .extracting("field").isEqualTo("startingPrice");
    }

    @Test
    void rejectsAnAuctionWithoutACategoryOrWithoutAClosingTime() {
        assertThatThrownBy(() -> new NewAuction("Vintage camera", "A description", null, new BigDecimal("120"), NOW, null))
                .isInstanceOf(InvalidAuctionException.class)
                .extracting("field").isEqualTo("category");
        assertThatThrownBy(() -> auction("Vintage camera", "120", null, null))
                .isInstanceOf(InvalidAuctionException.class)
                .extracting("field").isEqualTo("closesAt");
    }

    @Test
    void acceptsTheMaximumPriceAndRejectsMoreAtOnce() {
        assertThat(auction("Vintage camera", "999999.99", NOW, null).startingPrice()).isEqualByComparingTo("999999.99");
        assertThatThrownBy(() -> auction("Vintage camera", "1000000.00", NOW, null))
                .extracting("field").isEqualTo("startingPrice");
        assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> assertThatThrownBy(() -> auction("Vintage camera", "1e10000000", NOW, null))
                        .extracting("field").isEqualTo("startingPrice"));
    }

    @Test
    void rejectsAClosingTimeLessThanOneMinuteAhead() {
        NewAuction auction = auction("Vintage camera", "120", NOW.plusSeconds(30), null);

        assertThatThrownBy(() -> auction.requireClosingAfter(NOW))
                .extracting("field").isEqualTo("closesAt");
    }

    @Test
    void acceptsAClosingTimeExactlyOneMinuteAhead() {
        auction("Vintage camera", "120", NOW.plusSeconds(60), null).requireClosingAfter(NOW);
    }

    @Test
    void rejectsAnImageUrlThatIsNotAWebAddress() {
        assertThatThrownBy(() -> auction("Vintage camera", "120", NOW, "javascript:alert(1)"))
                .extracting("field").isEqualTo("imageUrl");
    }

    @Test
    void treatsABlankImageUrlAsNoPhoto() {
        assertThat(auction("Vintage camera", "120", NOW, "  ").imageUrl()).isNull();
    }
}