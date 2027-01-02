package com.liveauctions.api.auction.domain;

/** The photo of an item, as the publish form prepares it: a JPEG of 700 KB at most (GPW-152). It is never saved. */
public record ItemPhoto(byte[] jpeg) {

    public static final int MAXIMUM_BYTES = 700 * 1024;

    /** The first bytes decide, because the type that the client writes can be wrong. */
    public ItemPhoto {
        boolean isJpeg = jpeg != null && jpeg.length >= 3
                && jpeg[0] == (byte) 0xFF && jpeg[1] == (byte) 0xD8 && jpeg[2] == (byte) 0xFF;
        if (!isJpeg || jpeg.length > MAXIMUM_BYTES) {
            throw new InvalidAuctionException("photo", "The photo must be a JPEG of at most 700 KB.");
        }
    }
}
