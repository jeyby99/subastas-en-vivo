package com.liveauctions.api.user.domain;

/** What a user types to sign in. */
public record Credentials(String email, String password) {

    public Credentials {
        email = Emails.normalize(email);
        if (password == null || password.isEmpty()) {
            throw new InvalidUserException("password", "Enter your password.");
        }
    }

    @Override
    public String toString() {
        return "Credentials[email=" + email + "]";
    }
}