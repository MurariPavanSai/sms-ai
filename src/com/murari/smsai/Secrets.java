package com.murari.smsai;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Recognises one-time codes and bank messages, which the app must never read out. It would rather hide too much than too little. */
final class Secrets {
    private static final String BANKS = "\\bbank\\b|hdfc|icici|\\bsbi\\b|\\baxis\\b|kotak|\\bidfc|indusind|canara|\\bpnb\\b|\\biob\\b|\\brbl\\b|paytm|phonepe|google pay|\\bg ?pay\\b|\\bbhim\\b|\\bcred\\b|razorpay|bajaj fin|"
            + "american express|\\bamex\\b|mastercard|\\bvisa\\b|paypal|zerodha|groww|mutual fund";
    private static final Pattern
            CODE = Pattern.compile("\\botps?\\b|\\bo\\.t\\.p|one[ -]?time (pass|pin|code)|one[ -]?time[ -]?password|pass ?code|\\b2fa\\b|two[ -](factor|step)|\\bcvv\\b|\\bm-?pin\\b|"
                    + "(verification|security|log-?in|sign-?in|access|authentication|authori[sz]ation|confirmation|activation|recovery|reset|backup|registration) (code|pin|number)|"
                    + "(do not|don'?t|never) (share|disclose|forward|reveal)|sensitive notification content hidden|\u0913\u091F\u0940\u092A\u0940|\u0B93\u0B9F\u0BBF\u0BAA\u0BBF|\u0C13\u0C1F\u0C40\u0C2A\u0C40"),
            CODE_HINT = Pattern.compile("\\b(code|pin|password|verify|verifying|verification)\\b|\u0915\u094B\u0921|\u0B95\u0BC1\u0BB1\u0BBF\u0BAF\u0BC0\u0B9F\u0BC1"),
            NUMBER = Pattern.compile("(?<!\\d)\\d(?:[ -]?\\d){3,7}(?!\\d)|\\b(?=[a-z]*\\d)(?=\\d*[a-z])[a-z0-9]{5,8}\\b"),
            ONLY_NUMBER = Pattern.compile("[^\\p{L}\\d]*\\d(?:[ -]?\\d){3,7}[^\\p{L}\\d]*"),
            BANK = Pattern.compile("\\b(debited|credited|withdrawn|upi|neft|imps|rtgs|ifsc|net ?banking|txn|transaction|a/c|acct|emi|e-?statement|bank statement|"
                    + "(available|avl|avbl|avail|closing|account|a/c) bal(ance)?|(minimum|total|min) (amount )?due|(credit|debit|atm) card|(card|account) (ending|no|number|x+))\\b"),
            AMOUNT = Pattern.compile("(\\brs\\b\\.?|\\binr\\b|\u20B9) ?\\d"),
            PAID = Pattern.compile("\\b(paid|sent|received|spent|transfer|transferred|payment|balance|due|refund|refunded|bill)\\b"),
            SENDER = Pattern.compile(BANKS),
            APP = Pattern.compile(BANKS + "|bank|nbu\\.paisa|npci|\\bupi|wallet|authenticator|dreamplug|com\\.sbi|\\.axis|messaging|\\.mms|\\bsms\\b|truecaller|com\\.murari\\.smsai");

    /** True for a one-time code, a password, or a message that is only a short number. */
    static boolean code(String text) {
        String s = plain(text);
        if (CODE.matcher(s).find() || CODE_HINT.matcher(s).find() && NUMBER.matcher(s).find()) return true;
        for (String line : s.split("\n")) if (ONLY_NUMBER.matcher(line.replaceFirst("^[^:]{0,60}: ", "")).matches()) return true;   // "OTP" and the number can come in two messages
        return false;
    }

    static boolean bank(String sender, String text) {
        String s = plain(sender + "\n" + text);
        return SENDER.matcher(plain(sender)).find() || BANK.matcher(s).find() || AMOUNT.matcher(s).find() && PAID.matcher(s).find();
    }

    static boolean hidden(String sender, String text) { return code(sender + "\n" + text) || bank(sender, text); }

    /** Bank, payment, authenticator and SMS apps cannot be picked at all. */
    static boolean app(String packageName, String label) { return APP.matcher(plain(packageName + "\n" + label)).find(); }

    /** Undoes look-alike digits and invisible characters. */
    private static String plain(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKC).replaceAll("[\\p{Cf}]", "").toLowerCase(Locale.ROOT).replace('\u2019', '\'').replaceAll("[\\p{Zs}\\t]+", " ").replaceAll("[\\u2010-\\u2015]", "-");
        StringBuilder b = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) b.append(Character.isDigit(n.charAt(i)) ? (char) ('0' + Character.digit(n.charAt(i), 10)) : n.charAt(i));
        return b.toString();
    }
}
