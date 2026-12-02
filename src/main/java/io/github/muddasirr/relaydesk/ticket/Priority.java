package io.github.muddasirr.relaydesk.ticket;

public enum Priority {
    URGENT, HIGH, NORMAL, LOW;

    /** One step more urgent; URGENT stays URGENT. */
    public Priority escalate() {
        return this == URGENT ? URGENT : values()[ordinal() - 1];
    }

    public boolean moreUrgentThan(Priority other) {
        return ordinal() < other.ordinal();
    }
}
