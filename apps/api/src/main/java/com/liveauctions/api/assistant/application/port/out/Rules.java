package com.liveauctions.api.assistant.application.port.out;

import com.liveauctions.api.assistant.domain.Passage;
import java.util.List;

/** The rules that the assistant can explain. The id of each one is its code, such as BR-003. */
public interface Rules {

    List<Passage> all();
}
