package com.liveauctions.api.shared.realtime;

/** Sends an event to every open screen, whichever instance of the API it is connected to (GPW-150). */
public interface LiveMessages {

    /**
     * Must be called after the commit. It does not wait for the other instances.
     *
     * @throws org.springframework.messaging.MessagingException if the screens of this instance cannot get it
     */
    void send(String destination, Object event);
}
