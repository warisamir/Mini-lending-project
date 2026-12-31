package com.waris.lending.loan.document;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Something that should not turn up again in the application of another person. Only a keyed hash of it is stored, so the
 * database does not reveal the original.
 */
record Fingerprint(Kind kind, String value) {

    public enum Kind {
        FILE,
        /** The dates, amounts and balances of a bank statement. A changed name does not change them. */
        TRANSACTIONS,
        PAN
    }

    static List<Fingerprint> of(DocumentKind kind, String sha256, List<String> pages, DocumentCipher cipher) {
        List<Fingerprint> found = new ArrayList<>();
        found.add(seal(Kind.FILE, sha256, cipher));
        if (kind == DocumentKind.BANK_STATEMENT) {
            // Tax numbers in a bank statement can be those of customers.
            BankStatement.read(pages).ifPresent(statement -> found.add(seal(Kind.TRANSACTIONS,
                    statement.entries().stream().map(entry -> entry.date() + " " + entry.amount() + " " + entry.balance())
                            .collect(Collectors.joining(";")), cipher)));
        } else {
            TaxNumbers.in(String.join("\n", pages)).businessPans().forEach(pan -> found.add(seal(Kind.PAN, pan, cipher)));
        }
        return found;
    }

    private static Fingerprint seal(Kind kind, String value, DocumentCipher cipher) {
        return new Fingerprint(kind, cipher.fingerprint(kind + ":" + value));
    }

}
