package com.waris.lending.loan.check;

import static com.waris.lending.loan.shared.Fact.concern;
import static com.waris.lending.loan.shared.Fact.good;
import static com.waris.lending.loan.shared.Fact.plain;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import com.waris.lending.loan.application.BusinessType;
import com.waris.lending.loan.document.DocumentKind;
import com.waris.lending.loan.document.DocumentReading;
import com.waris.lending.loan.document.DocumentService.Original;
import com.waris.lending.loan.document.FieldName;
import com.waris.lending.loan.document.TaxNumbers;
import com.waris.lending.loan.shared.Fact;

/**
 * A3: does every document belong to the business that applies? Plain code, so names and tax numbers never reach a model.
 * The findings never contain a tax number. A similar name is always left to a person.
 */
final class BusinessIdentity {

    private static final Map<DocumentKind, FieldName> NAME_FIELDS = new EnumMap<>(Map.of(
            DocumentKind.BANK_STATEMENT, FieldName.ACCOUNT_HOLDER,
            DocumentKind.GST_ANNUAL_RETURN, FieldName.BUSINESS_NAME,
            DocumentKind.REGISTRATION_CERTIFICATE, FieldName.BUSINESS_NAME));

    private final String businessName;
    private final BusinessType businessType;
    private final List<Fact> facts = new ArrayList<>();

    private BusinessIdentity(String businessName, BusinessType businessType) {
        this.businessName = businessName;
        this.businessType = businessType;
    }

    /** @param readings what the document agent found, newest first */
    static List<Fact> check(String businessName, BusinessType businessType, List<Original> originals,
            List<DocumentReading> readings) {
        var identity = new BusinessIdentity(businessName, businessType);
        for (DocumentKind kind : DocumentKind.values()) {
            identity.name(kind, newest(originals, kind),
                    readings.stream().filter(reading -> reading.kind() == kind).findFirst());
        }
        identity.taxNumbers(newest(originals, DocumentKind.GST_ANNUAL_RETURN),
                newest(originals, DocumentKind.REGISTRATION_CERTIFICATE));
        identity.facts.add(plain("official-registers",
                "Nobody has looked the business up in the official registers yet. A person has to do that."));
        return List.copyOf(identity.facts);
    }

    private void name(DocumentKind kind, Optional<String> text, Optional<DocumentReading> reading) {
        String id = slug(kind) + "-name";
        Optional<String> found = reading.flatMap(one -> one.text(NAME_FIELDS.get(kind)));
        if (found.isPresent()) {
            String name = "The name on the " + words(kind);
            if (BusinessNames.same(found.get(), businessName)) {
                facts.add(good(id, name + " matches the application."));
            } else if (BusinessNames.similar(found.get(), businessName)) {
                facts.add(concern(id, name + " is similar to the business name in the application, but not the same. "
                        + "A person has to compare them."));
            } else {
                facts.add(concern(id, name + " is not the business name in the application."));
            }
        } else if (text.isPresent()) {
            facts.add(BusinessNames.appearsIn(businessName, text.get())
                    ? plain(id, "The business name appears in the " + words(kind)
                            + ". A person has to check that the document is about this business.")
                    : concern(id, "The business name does not appear in the " + words(kind) + "."));
        }
    }

    private void taxNumbers(Optional<String> gstReturn, Optional<String> certificate) {
        Set<String> all = new TreeSet<>();
        gstReturn.map(TaxNumbers::in).ifPresent(numbers -> {
            all.addAll(numbers.businessPans());
            gstin(numbers.gstins());
        });
        Set<String> onCertificate = certificate.map(TaxNumbers::in).map(TaxNumbers::businessPans).orElse(Set.of());
        if (!all.isEmpty() && !onCertificate.isEmpty()) {
            facts.add(all.equals(onCertificate)
                    ? good("pan-same", "The GST annual return and the registration certificate belong to the same PAN.")
                    : concern("pan-same", "The GST annual return and the registration certificate belong to different "
                            + "PANs."));
        }
        all.addAll(onCertificate);
        if (all.size() == 1) {
            panType(all.iterator().next());
        }
    }

    private void gstin(Set<String> found) {
        if (found.size() != 1) {
            facts.add(concern("gstin", found.isEmpty() ? "The GST annual return shows no GSTIN."
                    : "The GST annual return shows more than one GSTIN."));
        } else if (TaxNumbers.hasValidCheckDigit(found.iterator().next())) {
            facts.add(plain("gstin", "The GSTIN on the GST annual return is written correctly. That does not show that "
                    + "it is active."));
        } else {
            facts.add(concern("gstin", "The GSTIN on the GST annual return cannot exist: its check digit is wrong."));
        }
    }

    /** The fourth letter of a PAN says what kind of person or business owns it. */
    private void panType(String pan) {
        char expected = switch (businessType) {
            case SOLE_PROPRIETORSHIP -> 'P';
            case PARTNERSHIP, LLP -> 'F';
            case PRIVATE_LIMITED, PUBLIC_LIMITED -> 'C';
        };
        String type = switch (businessType) {
            case SOLE_PROPRIETORSHIP -> "a sole proprietorship";
            case PARTNERSHIP -> "a partnership";
            case LLP -> "an LLP";
            case PRIVATE_LIMITED, PUBLIC_LIMITED -> "a company";
        };
        facts.add(pan.charAt(3) == expected
                ? good("pan-type", "The PAN in the documents is of the kind that " + type + " has.")
                : concern("pan-type", "The PAN in the documents is not of the kind that " + type + " has."));
    }

    private static Optional<String> newest(List<Original> originals, DocumentKind kind) {
        return originals.stream().filter(original -> original.kind() == kind).findFirst()
                .map(original -> String.join("\n", original.pages()));
    }

    private static String slug(DocumentKind kind) {
        return kind.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private static String words(DocumentKind kind) {
        return kind.name().toLowerCase(Locale.ROOT).replace('_', ' ').replace("gst", "GST");
    }

}
