package io.github.muddasirr.relaydesk.triage;

import java.util.Locale;
import java.util.regex.Pattern;

import io.github.muddasirr.relaydesk.ticket.Category;
import io.github.muddasirr.relaydesk.ticket.Priority;

/** Deterministic rules. Used when no API key is configured, and as the fallback when the model refuses. */
public class KeywordTriager implements Triager {

    private static final Pattern BILLING = Pattern.compile("\\b(refund|invoice|charged?|billing|payment|card|subscription)\\b");
    private static final Pattern ACCOUNT = Pattern.compile("\\b(password|login|log in|2fa|locked|sign in|account access)\\b");
    private static final Pattern TECHNICAL = Pattern.compile("\\b(error|bug|crash|broken|500|timeout|api|not working|fails?)\\b");
    private static final Pattern URGENT = Pattern.compile("\\b(outage|down for everyone|production down|security|breach|data loss|hacked)\\b");
    private static final Pattern HIGH = Pattern.compile("\\b(urgent|asap|blocked|cannot access|can't access|down)\\b");

    @Override
    public Result triage(String subject, String body) {
        String text = (subject + " " + body).toLowerCase(Locale.ROOT);
        Category category = BILLING.matcher(text).find() ? Category.BILLING
                : ACCOUNT.matcher(text).find() ? Category.ACCOUNT
                : TECHNICAL.matcher(text).find() ? Category.TECHNICAL
                : Category.GENERAL;
        Priority priority = URGENT.matcher(text).find() ? Priority.URGENT
                : HIGH.matcher(text).find() ? Priority.HIGH
                : Priority.NORMAL;
        String summary = subject.length() > 120 ? subject.substring(0, 117) + "..." : subject;
        return new Result(new Triage(category, priority, summary, null), "rules", false);
    }
}
