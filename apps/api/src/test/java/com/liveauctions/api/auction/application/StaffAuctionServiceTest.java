package com.liveauctions.api.auction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.liveauctions.api.auction.application.port.in.StaffAuction;
import com.liveauctions.api.auction.domain.InvalidAuctionException;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** GPW-146: pages of 50, over a list in memory with 120 auctions. */
class StaffAuctionServiceTest {

    private static final List<StaffAuction> ALL = IntStream.range(0, 120).mapToObj(n -> new StaffAuction(
            null, "Auction " + n, null, null, null, n, null, "Ana", "ana@test.local", null, null, null)).toList();

    private final StaffAuctionService service = new StaffAuctionService(
            (offset, limit) -> ALL.stream().skip(offset).limit(limit).toList());

    @ParameterizedTest
    @CsvSource({"1, 0, 50", "2, 50, 100", "3, 100, 120", "4, 120, 120", "2147483647, 120, 120"})
    void givesTheAuctionsOfThePage(int page, int from, int to) {
        assertThat(service.list(page)).isEqualTo(ALL.subList(from, to));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void theFirstPageIsOne(int page) {
        assertThatThrownBy(() -> service.list(page)).isInstanceOf(InvalidAuctionException.class)
                .hasFieldOrPropertyWithValue("field", "page");
    }
}
