package com.liveauctions.api.user.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/** One rule for emails, shared by registration and sign-in. */
final class Emails {

    private static final Pattern SHAPE = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final int MAXIMUM_LENGTH = 254;

    private Emails() {
    }

    static String normalize(String email) {
        String value = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        if (value.length() > MAXIMUM_LENGTH || !SHAPE.matcher(value).matches()) {
            throw new InvalidUserException("email", "Enter a valid email address.");
        }
        return value;
    }
}