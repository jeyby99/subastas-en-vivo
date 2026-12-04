package com.liveauctions.api.user.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RegistrationTest {

    @Test
    void trimsTheTextsAndStoresTheEmailInLowerCase() {
        Registration registration = new Registration("  Ana  ", "  Ana@Mail.COM ", "secret-123", " Quito ");

        assertThat(registration.displayName()).isEqualTo("Ana");
        assertThat(registration.email()).isEqualTo("ana@mail.com");
        assertThat(registration.city()).isEqualTo("Quito");
    }

    @Test
    void rejectsAnInvalidEmail() {
        assertThatThrownBy(() -> new Registration("Ana", "ana.mail.com", "secret-123", "Quito"))
                .isInstanceOf(InvalidUserException.class)
                .extracting("field").isEqualTo("email");
    }

    @Test
    void rejectsAPasswordShorterThanEightCharactersOrLongerThan72Bytes() {
        assertThatThrownBy(() -> new Registration("Ana", "ana@mail.com", "short", "Quito"))
                .extracting("field").isEqualTo("password");
        // 37 characters, but "ñ" takes 2 bytes in UTF-8: 74 bytes.
        assertThatThrownBy(() -> new Registration("Ana", "ana@mail.com", "ñ".repeat(37), "Quito"))
                .extracting("field").isEqualTo("password");
    }

    @Test
    void neverPrintsThePassword() {
        Registration registration = new Registration("Ana", "ana@mail.com", "secret-123", "Quito");

        assertThat(registration.toString()).doesNotContain("secret-123");
    }
}