package com.liveauctions.api.user.domain;

import java.nio.charset.StandardCharsets;

/** A valid sign-up request: texts trimmed, email in lower case, password within BCrypt limits. */
public record Registration(String displayName, String email, String password, String city) {

    public static final int MINIMUM_PASSWORD_LENGTH = 8;
    public static final int MAXIMUM_PASSWORD_BYTES = 72;

    public Registration {
        displayName = requireText("displayName", displayName, 2, 60);
        email = Emails.normalize(email);
        password = requirePassword(password);
        city = requireText("city", city, 2, 60);
    }

    /** Leaves the password out, so a log line can never print it. */
    @Override
    public String toString() {
        return "Registration[displayName=" + displayName + ", email=" + email + ", city=" + city + "]";
    }

    private static String requireText(String field, String value, int minimum, int maximum) {
        String text = value == null ? "" : value.strip();
        if (text.length() < minimum || text.length() > maximum) {
            throw new InvalidUserException(field,
                    "The " + field + " must have between " + minimum + " and " + maximum + " characters.");
        }
        return text;
    }

    private static String requirePassword(String password) {
        if (password == null || password.length() < MINIMUM_PASSWORD_LENGTH) {
            throw new InvalidUserException("password", "The password must have at least 8 characters.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAXIMUM_PASSWORD_BYTES) {
            throw new InvalidUserException("password", "The password must have at most 72 bytes.");
        }
        return password;
    }
}