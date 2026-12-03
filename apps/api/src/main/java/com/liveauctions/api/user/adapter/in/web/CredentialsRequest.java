package com.liveauctions.api.user.adapter.in.web;

import com.liveauctions.api.user.domain.Credentials;

/** JSON body of POST /api/auth/login. */
record CredentialsRequest(String email, String password) {

    Credentials toCredentials() {
        return new Credentials(email, password);
    }

    @Override
    public String toString() {
        return "CredentialsRequest[email=" + email + "]";
    }
}