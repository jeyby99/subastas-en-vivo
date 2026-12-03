package com.liveauctions.api.user.application.port.out;

/** Turns a password into a one-way hash and checks a password against it (BCrypt in production). */
public interface PasswordHasher {

    String hash(String rawPassword);

    boolean matches(String rawPassword, String passwordHash);
}