package io.github.muddasirr.relaydesk.triage;

public interface Triager {

    Result triage(String subject, String body);

    /** {@code fallback} is true when the primary model could not be used and rules decided instead. */
    record Result(Triage triage, String by, boolean fallback) {}
}
