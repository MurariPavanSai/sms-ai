package com.murari.smsai;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Recognises one-time codes and bank messages, which the app must never read out. It would rather hide too much than too little. */
final class Secrets {
    private static final String BANKS = "\\bbank\\b|hdfc|icici|\\bsbi\\b|\\baxis\\b|kotak|\\bidfc|indusind|canara|\\bpnb\\b|\\biob\\b|\\brbl\\b|paytm|phonepe|google pay|\\bg ?pay\\b|\\bbhim\\b|\\bcred\\b|razorpay|bajaj fin|"
            + "american express|\\bamex\\b|mastercard|\\bvisa\\b|paypal|zerodha|groww|mutual fund|"
            + "wells ?fargo|\\bciti\\b|citibank|capital one|\\bhsbc\\b|barclays|lloyds|natwest|santander|monzo|revolut|\\bn26\\b|\\bbbva\\b|nubank|\\bdbs\\b|\\bocbc\\b|\\buob\\b|westpac|commbank|"
            + "venmo|\\bzelle\\b|cash ?app\\b|transferwise|klarna|alipay|gcash|m-?pesa|mercado ?pago|coinbase|binance|\\bbanco\\b|\\bbanca\\b|\\bbanque\\b|sparkasse|\u94F6\u884C|\u9280\u884C|\uC740\uD589|\u0431\u0430\u043D\u043A|\u0628\u0646\u0643";
    /** The word for a code in other languages. Accents are already gone. Only counts together with a number. */
    private static final String CODE_WORDS = "\\b(codigo|codice|kode|kod|kodu|kodi|koodi|clave|tan|contrasena|senha|passwort|kennwort|mot de passe|wachtwoord|sifre|haslo|heslo|parola|ma xac (nhan|minh|thuc)|mat khau)\\b|[a-z]{4,}(code|passwort)\\b|"
            + "\u043A\u043E\u0434|\u043F\u0430\u0440\u043E\u043B|\u03BA\u03C9\u03B4\u03B9\u03BA|\u0631\u0645\u0632|\u06A9\u062F|\u0643\u0644\u0645\u0629 \u0627\u0644\u0645\u0631\u0648\u0631|\u05E7\u05D5\u05D3|\u0E23\u0E2B\u0E31\u0E2A|\u9A8C\u8BC1|\u9A57\u8B49|\u6821\u9A8C\u7801|\u5BC6\u7801|\u5BC6\u78BC|\u8A8D\u8A3C|\u30B3\u30FC\u30C9|\u6697\u8A3C|\u30D1\u30B9\u30EF\u30FC\u30C9|\uC778\uC99D|\uBE44\uBC00\uBC88\uD638";
    private static final String MONEY = "(\\brs\\b\\.?|\\b(inr|usd|eur|gbp|aud|cad|sgd|aed|sar|myr|idr|php|thb|brl|mxn|zar|ngn|kes|jpy|cny|krw|chf|sek|nok|dkk|pln)\\b|[$\u20AC\u00A3\u00A5\u20B9\u20A9\u20BA\u20BD\u20AB\u0E3F\u20A6\u20B1\u20AA])";
    private static final Pattern
            CODE = Pattern.compile("\\botps?\\b|\\bo\\.t\\.p|one[ -]?time (pass|pin|code)|one[ -]?time[ -]?password|pass ?code|\\b2fa\\b|two[ -](factor|step)|\\bcvv\\b|\\bm-?pin\\b|"
                    + "(verification|security|log-?in|sign-?in|access|authentication|authori[sz]ation|confirmation|activation|recovery|reset|backup|registration) (code|pin|number)|"
                    + "(do not|don'?t|never) (share|disclose|forward|reveal)|sensitive notification content hidden|\u0913\u091F\u0940\u092A\u0940|\u0B93\u0B9F\u0BBF\u0BAA\u0BBF|\u0C13\u0C1F\u0C40\u0C2A\u0C40|\u0993\u099F\u09BF\u09AA\u09BF|\u0C92\u0C9F\u0CBF\u0CAA\u0CBF|\u0D12\u0D1F\u0D3F\u0D2A\u0D3F|\u0A93\u0A9F\u0AC0\u0AAA\u0AC0"),
            CODE_HINT = Pattern.compile("\\b(code|pin|password|verify|verifying|verification)\\b|\u0915\u094B\u0921|\u0B95\u0BC1\u0BB1\u0BBF\u0BAF\u0BC0\u0B9F\u0BC1|" + CODE_WORDS),
            NUMBER = Pattern.compile("(?<!\\d)\\d(?:[ -]?\\d){3,7}(?!\\d)|\\b(?=[a-z]*\\d)(?=\\d*[a-z])[a-z0-9]{5,8}\\b"),
            ONLY_NUMBER = Pattern.compile("[^\\p{L}\\d]*\\d(?:[ -]?\\d){3,7}[^\\p{L}\\d]*"),
            BANK = Pattern.compile("\\b(debited|credited|withdrawn|upi|neft|imps|rtgs|ifsc|net ?banking|txn|transaction|a/c|acct|emi|e-?statement|bank statement|"
                    + "(available|avl|avbl|avail|closing|account|a/c) bal(ance)?|(minimum|total|min) (amount )?due|(credit|debit|atm) card|(card|account) (ending|no|number|x+)|"
                    + "iban|sepa|sort code|routing number|direct debit|wire transfer|overdraft|standing order|kontostand|abgebucht|gutgeschrieben|uberweisung|lastschrift|virement|prelevement|carte bancaire|transferencia|tarjeta de (credito|debito)|cartao de (credito|debito)|bonifico|carta di credito)\\b"),
            AMOUNT = Pattern.compile(MONEY + " ?\\d|\\d ?" + MONEY),
            PAID = Pattern.compile("\\b(paid|sent|received|spent|transfer|transferred|payment|purchase|charged|balance|due|refund|refunded|bill|pago|pagado|pagamento|pagato|recibido|recebido|ricevuto|enviado|compra|saldo|cargo de|paye|paiement|recu|achat|solde|bezahlt|erhalten|zahlung|betaald|ontvangen)\\b"),
            SENDER = Pattern.compile(BANKS),
            APP = Pattern.compile(BANKS + "|bank|nbu\\.paisa|npci|\\bupi|wallet|authenticator|dreamplug|com\\.sbi|\\.axis|messaging|\\.mms|\\bsms\\b|truecaller|com\\.murari\\.smsai|com\\.chase|com\\.citi|com\\.ing\\.|authy|password|bitwarden|lastpass|dashlane|\\bokta\\b|duosecurity");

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

    /** Undoes look-alike digits, accents on Latin letters and invisible characters. */
    private static String plain(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKC).replaceAll("[\\p{Cf}]", "").toLowerCase(Locale.ROOT).replace('\u2019', '\'').replaceAll("[\\p{Zs}\\t]+", " ").replaceAll("[\\u2010-\\u2015]", "-");
        StringBuilder b = new StringBuilder(n.length());
        for (char c : n.toCharArray()) {
            if (Character.isDigit(c)) c = (char) ('0' + Character.digit(c, 10));
            else if (c >= '\u00C0' && c <= '\u024F' || c >= '\u1E00' && c <= '\u1EFF') c = c == '\u0131' ? 'i' : c == '\u0142' ? 'l' : Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0);
            b.append(c);
        }
        return b.toString();
    }
}
