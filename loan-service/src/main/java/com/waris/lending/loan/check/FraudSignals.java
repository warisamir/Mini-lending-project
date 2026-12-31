package com.waris.lending.loan.check;

import static com.waris.lending.loan.shared.Fact.concern;
import static com.waris.lending.loan.shared.Fact.plain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.waris.lending.loan.check.CashFlow.Money;
import com.waris.lending.loan.document.BankStatement;
import com.waris.lending.loan.document.BankStatement.Entry;
import com.waris.lending.loan.document.DocumentService.Reused;
import com.waris.lending.loan.shared.Fact;
import com.waris.lending.loan.shared.Rupees;

/**
 * A5: warning signs for a person to look at. Plain code, so a document cannot talk it out of a finding. Each sign can
 * have an honest explanation, so nothing here rejects an application.
 */
final class FraudSignals {

    /** PILOT DEFAULTS, to be reviewed with real statements. Shares are percent of all money that came in. */
    private static final int ROUND_TRIP_PAYMENT = 5;
    private static final int ROUND_TRIP_TOTAL = 10;
    private static final int ROUND_TRIP_DAYS = 3;
    private static final int LATE_DAYS = 10;
    private static final int LATE_SHARE = 35;
    private static final int LONG_ENOUGH_DAYS = 60;

    private FraudSignals() {
    }

    static List<Fact> find(Reused reused, Optional<BankStatement> statement) {
        List<Fact> facts = new ArrayList<>();
        shared("signal-same-file", "One of the files", reused.file().size(), facts);
        shared("signal-same-transactions", "The same list of bank transactions", reused.transactions().size(), facts);
        shared("signal-same-pan", "The same PAN", reused.pan().size(), facts);
        statement.ifPresent(found -> transactions(found, facts));
        if (facts.isEmpty()) {
            facts.add(plain("signals-none", statement.isPresent()
                    ? "None of the automatic warning signs were found. That does not prove that the documents are genuine."
                    : "No file or PAN is shared with another applicant. The transactions could not be checked."));
        }
        return List.copyOf(facts);
    }

    private static void shared(String id, String what, int applications, List<Fact> facts) {
        if (applications > 0) {
            facts.add(concern(id, what + " also appears in " + applications
                    + (applications == 1 ? " application" : " applications") + " of someone else."));
        }
    }

    private static void transactions(BankStatement statement, List<Fact> facts) {
        if (statement.unexplained() > 0) {
            facts.add(concern("signal-balances", "In " + statement.unexplained()
                    + (statement.unexplained() == 1 ? " line" : " lines") + " of the bank statement, the amount does not "
                    + "fit the balances. The line may be changed or only badly readable."));
        }
        BigDecimal in = Money.sum(statement.entries(), Entry::isCredit);
        roundTrips(statement.entries(), in, facts);
        LocalDate last = statement.entries().get(statement.entries().size() - 1).date();
        if (ChronoUnit.DAYS.between(statement.entries().get(0).date(), last) >= LONG_ENOUGH_DAYS) {
            BigDecimal late = Money.sum(statement.entries(),
                    entry -> entry.isCredit() && entry.date().isAfter(last.minusDays(LATE_DAYS)));
            BigDecimal share = Money.percent(late, in);
            if (share.intValue() >= LATE_SHARE) {
                facts.add(concern("signal-late-money", Money.text(share) + "% of all money came in during the last "
                        + LATE_DAYS + " days of the bank statement."));
            }
        }
    }

    /** The same large amount comes in and soon goes out again, which makes the account look busier than it is. */
    private static void roundTrips(List<Entry> entries, BigDecimal in, List<Fact> facts) {
        List<Entry> payments = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (int i = 0; i < entries.size(); i++) {
            Entry credit = entries.get(i);
            if (!credit.isCredit() || Money.percent(credit.amount(), in).intValue() < ROUND_TRIP_PAYMENT) {
                continue;
            }
            Optional<Entry> back = entries.subList(i + 1, entries.size()).stream()
                    .filter(entry -> entry.amount().negate().compareTo(credit.amount()) == 0
                            && !entry.date().isAfter(credit.date().plusDays(ROUND_TRIP_DAYS))
                            && payments.stream().noneMatch(used -> used == entry))
                    .findFirst();
            if (back.isPresent()) {
                payments.add(back.get());
                total = total.add(credit.amount());
                count++;
            }
        }
        BigDecimal share = Money.percent(total, in);
        if (count > 0 && share.intValue() >= ROUND_TRIP_TOTAL) {
            facts.add(concern("signal-round-trip", Rupees.format(total) + " in " + count
                    + (count == 1 ? " payment" : " payments") + " came in and went out again in the same amount within "
                    + ROUND_TRIP_DAYS + " days, " + Money.text(share) + "% of all money that came in."));
        }
    }

}
