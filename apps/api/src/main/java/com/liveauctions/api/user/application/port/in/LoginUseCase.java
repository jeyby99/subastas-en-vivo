package com.liveauctions.api.user.application.port.in;

import com.liveauctions.api.user.domain.Credentials;

public interface LoginUseCase {

    Session login(Credentials credentials);
}