package com.liveauctions.api.user.application.port.in;

import com.liveauctions.api.user.domain.UserAccount;
import java.util.UUID;

public interface CurrentUserUseCase {

    UserAccount current(UUID userId);
}