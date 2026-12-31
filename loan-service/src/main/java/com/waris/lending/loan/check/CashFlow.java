package com.waris.lending.loan.check;

import static com.waris.lending.loan.shared.Fact.concern;
import static com.waris.lending.loan.shared.Fact.good;
import static com.waris.lending.loan.shared.Fact.plain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

import com.waris.lending.loan.document.BankStatement;
import com.waris.lending.loan.document.BankStatement.Entry;
import com.waris.lending.loan.shared.Fact;
import com.waris.lending.loan.shared.Rupees;

/** The figures behind A4. All calculations are here, so the model only has to put them into words. */
final class CashFlow {

    /** PILOT DEFAULTS, to be reviewed with real statements. All in percent. */
    private static final int WEAK_MONTH = 50;
    private static final int STEADY_MONTH = 70;
    private static final int LARGE_SHARE = 40;
    private static final int FEWEST_MONTHS = 2;

    private CashFlow() {
    }

    static List<Fact> facts(BankStatement statement) {
        List<Entry> entries = statement.entries();
        LocalDate first = entries.get(0).date();
        LocalDate last = entries.get(entries.size() - 1).date();
        BigDecimal in = Money.sum(entries, Entry::isCredit);
        BigDecimal out = Money.sum(entries, entry -> !entry.isCredit()).negate();
        List<Fact> facts = new ArrayList<>();
        facts.add(plain("cash-period", "The bank statement shows " + entries.size() + " transactions in "
                + (ChronoUnit.DAYS.between(first, last) + 1) + " days, from " + first + " to " + last + "."));
        if (!statement.openingKnown()) {
            facts.add(plain("cash-opening",
                    "The bank statement gives no usable opening balance, so its first transaction is not counted."));
        }
        facts.add(plain("cash-totals", Rupees.format(in) + " came in and " + Rupees.format(out) + " went out."));
        if (out.compareTo(in) > 0) {
            facts.add(concern("cash-shortfall",
                    Rupees.format(out.subtract(in)) + " more went out than came in."));
        }
        months(entries, YearMonth.from(first), YearMonth.from(last), facts);
        balance(entries, facts);
        long bounced = entries.stream().filter(Entry::bounced).count();
        facts.add(bounced > 0
                ? concern("cash-bounced", bounced + (bounced == 1 ? " transaction looks" : " transactions look")
                        + " like a returned or bounced payment.")
                : plain("cash-bounced", "No transaction is described as a returned or bounced payment."));
        entries.stream().filter(Entry::isCredit).map(Entry::amount).max(BigDecimal::compareTo).ifPresent(largest -> {
            BigDecimal share = Money.percent(largest, in);
            String text = "The largest single payment received was " + Rupees.format(largest) + ", " + Money.text(share)
                    + "% of all money that came in.";
            facts.add(share.intValue() >= LARGE_SHARE ? concern("cash-largest", text) : plain("cash-largest", text));
        });
        return List.copyOf(facts);
    }

    /** Only full months are compared: the statement can start or end in the middle of one. */
    private static void months(List<Entry> entries, YearMonth first, YearMonth last, List<Fact> facts) {
        var received = new TreeMap<YearMonth, BigDecimal>();
        for (YearMonth month = first.plusMonths(1); month.isBefore(last); month = month.plusMonths(1)) {
            YearMonth current = month;
            received.put(month, Money.sum(entries,
                    entry -> entry.isCredit() && YearMonth.from(entry.date()).equals(current)));
        }
        if (received.size() < FEWEST_MONTHS) {
            facts.add(plain("cash-months", "The bank statement is too short to compare months."));
            return;
        }
        BigDecimal average = received.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(new BigDecimal(received.size()), 0, RoundingMode.HALF_UP);
        var weakest = received.entrySet().stream().min(Map.Entry.comparingByValue()).orElseThrow();
        String text = "In the " + received.size() + " full months, " + Rupees.format(average)
                + " came in per month on average. The weakest was " + weakest.getKey() + " with "
                + Rupees.format(weakest.getValue());
        if (average.signum() == 0) {
            facts.add(concern("cash-months", "No money came in during the " + received.size() + " full months."));
            return;
        }
        BigDecimal share = Money.percent(weakest.getValue(), average);
        String compared = text + ", " + Money.text(share) + "% of the average.";
        facts.add(share.intValue() < WEAK_MONTH ? concern("cash-months", compared)
                : share.intValue() >= STEADY_MONTH ? good("cash-months", compared) : plain("cash-months", compared));
    }

    private static void balance(List<Entry> entries, List<Fact> facts) {
        BigDecimal lowest = entries.stream().map(Entry::balance).min(BigDecimal::compareTo).orElseThrow();
        long days = entries.stream().filter(entry -> entry.balance().signum() < 0).map(Entry::date).distinct().count();
        facts.add(lowest.signum() < 0
                ? concern("cash-balance", "The account was overdrawn after transactions on " + days
                        + (days == 1 ? " day" : " days") + ", at worst by " + Rupees.format(lowest.abs()) + ".")
                : good("cash-balance", "The balance never fell below " + Rupees.format(lowest) + "."));
    }

    /** Small sums that the cash flow and the warning signs share. */
    static final class Money {

        private static final BigDecimal HUNDRED = new BigDecimal(100);

        private Money() {
        }

        static BigDecimal sum(List<Entry> entries, Predicate<Entry> wanted) {
            return entries.stream().filter(wanted).map(Entry::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        static BigDecimal percent(BigDecimal part, BigDecimal whole) {
            return whole.signum() == 0 ? BigDecimal.ZERO
                    : part.multiply(HUNDRED).divide(whole, 1, RoundingMode.HALF_UP);
        }

        static String text(BigDecimal value) {
            return value.stripTrailingZeros().toPlainString();
        }

    }

}
