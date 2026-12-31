package com.waris.lending.loan.shared;

import java.math.BigDecimal;

/** Writes amounts for people, with Indian digit groups. */
public final class Rupees {

    private static final BigDecimal LAKH = new BigDecimal("100000");

    private Rupees() {
    }

    /** For example Rs 10,00,000 (10 lakh). */
    public static String format(BigDecimal amount) {
        String plain = plain(amount);
        int point = plain.indexOf('.');
        String whole = point < 0 ? plain : plain.substring(0, point);
        String text = "Rs " + whole.replaceAll("(?<=\\d)(?=(\\d\\d)+\\d$)", ",") + plain.substring(whole.length());
        return amount.compareTo(LAKH) < 0 ? text : text + " (" + plain(amount.movePointLeft(5)) + " lakh)";
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

}
