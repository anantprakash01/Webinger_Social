package com.webinger.collab.chat.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * FR-51: hides emails and phone numbers before a message is stored, while the order is not completed, so deals stay
 * on the platform. The same rules as the frontend's maskContacts (features/chat/schemas.ts).
 */
public final class ContactMask {
    private ContactMask() {}

    /** Emails, including "(at)" / "[at]" and "(dot)" / "[dot]" spellings. */
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+\\s*(?:@|\\(at\\)|\\[at\\])\\s*[A-Za-z0-9-]+(?:\\s*(?:\\.|\\(dot\\)|\\[dot\\])\\s*[A-Za-z0-9-]+)+", Pattern.CASE_INSENSITIVE);
    /** Runs of digits with common separators; masked when they hold 7 or more digits (phone-like). */
    private static final Pattern PHONE_CANDIDATE = Pattern.compile("\\+?\\(?\\d[\\d\\s().\\-/]{5,}\\d");

    public record Masked(String text, boolean masked) {}

    public static Masked mask(String text) {
        boolean masked = false;
        Matcher e = EMAIL.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (e.find()) {
            masked = true;
            e.appendReplacement(sb, Matcher.quoteReplacement("[email hidden]"));
        }
        e.appendTail(sb);
        Matcher p = PHONE_CANDIDATE.matcher(sb.toString());
        StringBuilder out = new StringBuilder();
        while (p.find()) {
            String m = p.group();
            boolean phone = m.replaceAll("\\D", "").length() >= 7;
            if (phone) masked = true;
            p.appendReplacement(out, Matcher.quoteReplacement(phone ? "[phone hidden]" : m));
        }
        p.appendTail(out);
        return new Masked(out.toString(), masked);
    }
}
