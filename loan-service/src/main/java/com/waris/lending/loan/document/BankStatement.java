package com.waris.lending.loan.document;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The transactions of a bank statement, oldest first. Banks print them in many ways, so a line counts only if its amount
 * is exactly the difference between two balances.
 *
 * @param unexplained lines whose amount does not fit the balances. Either they were read wrongly or they were changed.
 * @param openingKnown false if the statement gives no usable opening balance. The first line is then not counted.
 */
public record BankStatement(List<Entry> entries, int unexplained, boolean openingKnown) {

    /** @param amount below zero for money paid out */
    public record Entry(LocalDate date, BigDecimal amount, BigDecimal balance, boolean bounced) {

        public boolean isCredit() {
            return amount.signum() > 0;
        }

    }

    private record Line(LocalDate date, List<BigDecimal> amounts, BigDecimal balance, boolean bounced) {
    }

    private static final int FEWEST_ENTRIES = 5;
    /** With more unexplained lines than one in this many, the layout was not understood. */
    private static final int ONE_IN = 5;
    private static final Pattern DATE = Pattern.compile(
            "^\\s*(\\d{4}-\\d{2}-\\d{2}|(\\d{1,2}[/.-]\\d{1,2}[/.-]|\\d{1,2}[ -][A-Za-z]{3,9}[ -])(\\d{4}|\\d{2}))\\b");
    private static final Pattern AMOUNT = Pattern.compile(
            "(?<![\\d.,])-?(?:\\d{1,3}(?:,\\d{2,3})+|\\d+)\\.\\d{2}(?![\\d.])(?:\\s*(?:Cr|Dr)\\b)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OPENING = Pattern.compile("(?i)(?:opening balance|balance b/?f|brought forward)(.*)");
    private static final Pattern BOUNCED = Pattern.compile("(?i)insufficient|dishonou?r|\\bbounced?\\b|\\bunpaid\\b"
            + "|\\b(?:chq|cheque|ecs|nach|ach)\\b.{0,20}\\b(?:ret|rtn|return|returned)\\b");

    /** Empty if the transactions cannot be followed. A person must then read the statement. */
    public static Optional<BankStatement> read(List<String> pages) {
        List<Line> lines = pages.stream().flatMap(String::lines).map(BankStatement::line).flatMap(Optional::stream)
                .toList();
        if (lines.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal opening = pages.stream().flatMap(String::lines).map(OPENING::matcher).filter(Matcher::find)
                .map(match -> amounts(match.group(1))).filter(found -> !found.isEmpty()).map(found -> found.get(0))
                .findFirst().orElse(null);
        List<Line> newestFirst = new ArrayList<>(lines);
        Collections.reverse(newestFirst);
        BankStatement forward = follow(lines, opening);
        BankStatement backward = follow(newestFirst, opening);
        BankStatement best = backward.unexplained() < forward.unexplained() ? backward : forward;
        boolean understood = best.entries().size() >= FEWEST_ENTRIES
                && best.unexplained() * ONE_IN <= best.entries().size() + best.unexplained();
        return understood ? Optional.of(best) : Optional.empty();
    }

    private static BankStatement follow(List<Line> lines, BigDecimal opening) {
        boolean openingKnown = opening != null && explains(opening, lines.get(0));
        BigDecimal balance = openingKnown ? opening : lines.get(0).balance();
        List<Entry> entries = new ArrayList<>();
        int unexplained = 0;
        for (Line line : openingKnown ? lines : lines.subList(1, lines.size())) {
            if (explains(balance, line)) {
                entries.add(new Entry(line.date(), line.balance().subtract(balance), line.balance(), line.bounced()));
            } else {
                unexplained++;
            }
            balance = line.balance();
        }
        return new BankStatement(List.copyOf(entries), unexplained, openingKnown);
    }

    private static boolean explains(BigDecimal before, Line line) {
        BigDecimal change = line.balance().subtract(before).abs();
        return change.signum() != 0 && line.amounts().stream().anyMatch(amount -> amount.compareTo(change) == 0);
    }

    /** A date, a description, one or two amounts and the balance. */
    private static Optional<Line> line(String text) {
        Matcher match = DATE.matcher(text);
        if (!match.find()) {
            return Optional.empty();
        }
        String date = match.group(3) != null && match.group(3).length() == 2 ? match.group(2) + "20" + match.group(3)
                : match.group(1);
        String rest = text.substring(match.end());
        List<BigDecimal> amounts = amounts(rest);
        if (amounts.size() < 2) {
            return Optional.empty();
        }
        return FieldValue.date(date).map(day -> new Line(LocalDate.parse(day),
                amounts.subList(0, amounts.size() - 1).stream().map(BigDecimal::abs).toList(),
                amounts.get(amounts.size() - 1), BOUNCED.matcher(rest).find()));
    }

    private static List<BigDecimal> amounts(String text) {
        return AMOUNT.matcher(text).results().map(match -> FieldValue.amount(match.group())).flatMap(Optional::stream)
                .map(BigDecimal::new).toList();
    }

}
