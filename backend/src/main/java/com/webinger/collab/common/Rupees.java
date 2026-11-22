package com.webinger.collab.common;

/** "₹1,23,456.78": Indian digit grouping, like the frontend's formatMoney (en-IN). For display text only. */
public final class Rupees {
    private Rupees() {}

    public static String format(long paise) {
        String sign = paise < 0 ? "-" : "";
        long abs = Math.abs(paise);
        String digits = Long.toString(abs / 100);
        StringBuilder out = new StringBuilder();
        int n = digits.length();
        if (n <= 3) out.append(digits);
        else {
            String head = digits.substring(0, n - 3);
            for (int i = 0; i < head.length(); i++) {
                if (i > 0 && (head.length() - i) % 2 == 0) out.append(',');
                out.append(head.charAt(i));
            }
            out.append(',').append(digits.substring(n - 3));
        }
        return sign + "₹" + out + "." + String.format("%02d", abs % 100);
    }
}
