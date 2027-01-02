package com.liveauctions.api.auction.domain;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

/**
 * The data a seller sends to publish an item. The constructor enforces every rule of the
 * OpenAPI contract, so an invalid NewAuction can never exist anywhere in the application.
 */
public record NewAuction(
        String title,
        String description,
        Category category,
        BigDecimal startingPrice,
        Instant closesAt,
        String imageUrl) {

    /** Lengths of the texts. A suggestion is cut to the same ones (GPW-152). */
    public static final int MINIMUM_TITLE = 3;
    public static final int MAXIMUM_TITLE = 120;
    public static final int MAXIMUM_DESCRIPTION = 2000;

    /** Every bid must beat the current price by at least this amount (same value as the prototype). */
    public static final BigDecimal MINIMUM_RAISE = new BigDecimal("5.00");

    /**
     * The most that Stripe charges in one payment in USD: a higher price could never be paid. Check it
     * before setScale, which writes a number such as 1e50000000 in full and blocks a processor.
     */
    public static final BigDecimal MAXIMUM_AMOUNT = new BigDecimal("999999.99");

    /** The closing time must be at least this far in the future. */
    public static final Duration MINIMUM_DURATION = Duration.ofMinutes(1);

    public NewAuction {
        title = title == null ? "" : title.strip();
        if (title.length() < MINIMUM_TITLE || title.length() > MAXIMUM_TITLE) {
            throw new InvalidAuctionException("title", "The title must have between 3 and 120 characters.");
        }

        description = description == null ? "" : description.strip();
        if (description.length() > MAXIMUM_DESCRIPTION) {
            throw new InvalidAuctionException("description", "The description can have at most 2000 characters.");
        }

        if (category == null) {
            throw new InvalidAuctionException("category", "Choose a category.");
        }

        if (startingPrice == null || startingPrice.compareTo(BigDecimal.ONE) < 0 || startingPrice.scale() > 2) {
            throw new InvalidAuctionException("startingPrice", "The starting price must be at least 1.00 with at most two decimals.");
        }
        if (startingPrice.compareTo(MAXIMUM_AMOUNT) > 0) {
            throw new InvalidAuctionException("startingPrice", "The starting price can be at most 999999.99.");
        }
        startingPrice = startingPrice.setScale(2);

        if (closesAt == null) {
            throw new InvalidAuctionException("closesAt", "Choose the closing time.");
        }

        imageUrl = imageUrl == null || imageUrl.isBlank() ? null : imageUrl.strip();
        if (imageUrl != null && (imageUrl.length() > 500
                || !(imageUrl.startsWith("https://") || imageUrl.startsWith("http://")))) {
            throw new InvalidAuctionException("imageUrl", "The photo must be an http or https address of at most 500 characters.");
        }
    }

    /**
     * SHA-256 of the normalized request (GPW-229). A repeat with the same Idempotency-Key must have the
     * same fingerprint; another one means the key was reused with other data.
     */
    public String fingerprint() {
        String normalized = String.join("\n", title, description, category.name(), startingPrice.toPlainString(),
                closesAt.toString(), imageUrl == null ? "" : imageUrl);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java runtime has SHA-256", e);
        }
    }

    /** The closing time depends on the server clock, so it is checked when the auction is published. */
    public void requireClosingAfter(Instant now) {
        if (closesAt.isBefore(now.plus(MINIMUM_DURATION))) {
            throw new InvalidAuctionException("closesAt", "The auction must close at least one minute from now.");
        }
    }
}