package com.liveauctions.api.auction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** GPW-152, criterion 6. */
class ItemPhotoTest {

    private static byte[] jpegOf(int bytes) {
        byte[] jpeg = new byte[bytes];
        jpeg[0] = (byte) 0xFF;
        jpeg[1] = (byte) 0xD8;
        jpeg[2] = (byte) 0xFF;
        return jpeg;
    }

    @Test
    void aJpegOf700KbIsAccepted() {
        byte[] jpeg = jpegOf(700 * 1024);

        assertThat(new ItemPhoto(jpeg).jpeg()).isSameAs(jpeg);
    }

    @Test
    void oneByteMoreIsNot() {
        assertRefused(jpegOf(700 * 1024 + 1));
    }

    /** The bytes decide, because the type that the client writes can be wrong. */
    @Test
    void anotherFileIsNot() {
        assertRefused(null);
        assertRefused(new byte[0]);
        assertRefused(Arrays.copyOf(jpegOf(3), 2));
        assertRefused(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        assertRefused("<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes(StandardCharsets.UTF_8));
    }

    private static void assertRefused(byte[] file) {
        assertThatThrownBy(() -> new ItemPhoto(file)).asInstanceOf(type(InvalidAuctionException.class))
                .extracting(InvalidAuctionException::field).isEqualTo("photo");
    }
}
