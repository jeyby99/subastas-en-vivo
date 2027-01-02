package com.liveauctions.api.shared.n8n;

/** Who gets an e-mail of the workflow. */
public record Person(String name, String email) {

    public Person {
        name = N8nWebhook.oneLine(name);
    }

    /** Leaves the person out, so a log line can never print an address. */
    @Override
    public String toString() {
        return "Person[]";
    }
}
