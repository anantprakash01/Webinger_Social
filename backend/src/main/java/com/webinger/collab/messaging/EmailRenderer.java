package com.webinger.collab.messaging;

import org.springframework.web.util.HtmlUtils;

/** Plain-text and HTML versions of an outbox email: the body, an optional button to the app, and a footer. */
final class EmailRenderer {
    private EmailRenderer() {}

    static final String FOOTER = "You get this email because of your Webinger Collab account. Manage email settings in Settings → Notifications.";

    /** An app path ("/verify-email?token=…") becomes a full link on the web app; full URLs stay as they are. */
    static String absolute(String webBaseUrl, String link) {
        if (link == null || link.isBlank()) return null;
        if (link.startsWith("http://") || link.startsWith("https://")) return link;
        String base = webBaseUrl.endsWith("/") ? webBaseUrl.substring(0, webBaseUrl.length() - 1) : webBaseUrl;
        return base + (link.startsWith("/") ? link : "/" + link);
    }

    static String text(String body, String url) {
        return body + (url == null ? "" : "\n\nOpen: " + url) + "\n\n—\n" + FOOTER + "\n";
    }

    static String html(String subject, String body, String url) {
        String b = HtmlUtils.htmlEscape(body).replace("\n", "<br>");
        String button = url == null ? ""
                : "<p style=\"margin:24px 0\"><a href=\"" + HtmlUtils.htmlEscape(url) + "\" style=\"background:#D40000;color:#ffffff;text-decoration:none;"
                        + "padding:12px 20px;border-radius:8px;font-weight:600;display:inline-block\">Open Webinger Collab</a></p>"
                        + "<p style=\"color:#555;font-size:13px\">Or paste this link into your browser:<br><span style=\"word-break:break-all\">" + HtmlUtils.htmlEscape(url)
                        + "</span></p>";
        return "<!doctype html><html><body style=\"margin:0;background:#f4f4f4;font-family:Inter,Arial,sans-serif;color:#111\">"
                + "<div style=\"max-width:560px;margin:0 auto;padding:24px\"><div style=\"background:#ffffff;border-radius:12px;padding:28px\">"
                + "<p style=\"font-size:20px;font-weight:800;margin:0 0 4px\"><span style=\"color:#D40000\">W</span>ebinger <span style=\"font-size:12px;letter-spacing:.08em\">COLLAB</span></p>"
                + "<h1 style=\"font-size:18px;margin:20px 0 12px\">" + HtmlUtils.htmlEscape(subject) + "</h1>"
                + "<p style=\"font-size:15px;line-height:1.55;margin:0\">" + b + "</p>" + button + "</div>"
                + "<p style=\"color:#777;font-size:12px;line-height:1.5;margin:16px 4px\">" + HtmlUtils.htmlEscape(FOOTER) + "</p></div></body></html>";
    }
}
