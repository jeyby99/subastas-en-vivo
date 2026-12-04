package com.liveauctions.api.user.application.port.in;

import com.liveauctions.api.user.domain.Registration;

public interface RegisterUseCase {

    Session register(Registration registration);
}