package com.liveauctions.api.user.adapter.in.web;

import com.liveauctions.api.user.domain.Registration;

/** JSON body of POST /api/auth/register. */
record RegistrationRequest(String displayName, String email, String password, String city) {

    Registration toRegistration() {
        return new Registration(displayName, email, password, city);
    }

    @Override
    public String toString() {
        return "RegistrationRequest[displayName=" + displayName + ", email=" + email + ", city=" + city + "]";
    }
}