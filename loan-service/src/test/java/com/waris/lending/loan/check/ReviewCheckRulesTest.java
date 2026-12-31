package com.waris.lending.loan.check;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import com.waris.lending.loan.agent.Point;
import com.waris.lending.loan.application.BusinessType;
import com.waris.lending.loan.document.BankStatement;
import com.waris.lending.loan.document.BankStatement.Entry;
import com.waris.lending.loan.document.DocumentField;
import com.waris.lending.loan.document.DocumentKind;
import com.waris.lending.loan.document.DocumentReading;
import com.waris.lending.loan.document.DocumentService.Original;
import com.waris.lending.loan.document.DocumentService.Reused;
import com.waris.lending.loan.document.FieldName;
import com.waris.lending.loan.document.TaxNumbers;
import com.waris.lending.loan.shared.Fact;
import com.waris.lending.loan.shared.Fact.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The test sets of A3 and A5, and the figures and answer rules of A4. */
class ReviewCheckRulesTest {

    private static final String NAME = "Sharma Textiles Private Limited";
    private static final String COMPANY = "GSTIN 24AAACS1234K1Z";
    private static final Reused NOTHING_SHARED = new Reused(List.of(), List.of(), List.of());
    private static final LocalDate START = LocalDate.of(2025, 4, 1);

    // A3

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "M/s. SHARMA TEXTILES PVT. LTD. | GOOD    | matches",
            "Sharma Textile Private Limited | CONCERN | similar",
            "Sharma Textiles                | CONCERN | similar",
            "Sharma Textiles Exports LLP    | CONCERN | similar",
            "Sharma Steel Traders India Ltd | CONCERN | is not",
            "Private Limited                | CONCERN | is not" })
    void onlyTheSameNameMatches(String found, Kind kind, String words) {
        var reading = new DocumentReading(DocumentKind.BANK_STATEMENT,
                List.of(new DocumentField(FieldName.ACCOUNT_HOLDER, found, "page-1", found)));
        Fact fact = fact("bank-statement-name", identity(BusinessType.PRIVATE_LIMITED, List.of(), List.of(reading)));
        assertThat(fact.kind()).isEqualTo(kind);
        assertThat(fact.text()).contains(words);
    }

    @Test
    void aNameThatOnlyAppearsSomewhereIsNotAMatch() {
        assertThat(fact("bank-statement-name", identity(BusinessType.PRIVATE_LIMITED,
                List.of(bank("Paid to sharma textiles pvt ltd")), List.of())).kind()).isEqualTo(Kind.PLAIN);
        assertThat(fact("bank-statement-name", identity(BusinessType.PRIVATE_LIMITED, List.of(bank("Verma Steel")),
                List.of())).kind()).isEqualTo(Kind.CONCERN);
    }

    @ParameterizedTest
    @CsvSource({ "SOLE_PROPRIETORSHIP, P", "PARTNERSHIP, F", "LLP, F", "PRIVATE_LIMITED, C", "PUBLIC_LIMITED, C" })
    void thePanMustFitTheKindOfBusiness(BusinessType type, char letter) {
        for (char actual : "PFC".toCharArray()) {
            var facts = identity(type, List.of(gst("PAN AAA" + actual + "S1234K")), List.of());
            assertThat(fact("pan-type", facts).kind()).isEqualTo(actual == letter ? Kind.GOOD : Kind.CONCERN);
        }
    }

    @Test
    void taxNumbersAreComparedAndNeverShown() {
        var good = identity(BusinessType.PRIVATE_LIMITED,
                List.of(gst(COMPANY + lastOf(COMPANY)), certificate("PAN AAACS1234K")), List.of());
        assertThat(fact("gstin", good).kind()).isEqualTo(Kind.PLAIN);
        assertThat(fact("pan-same", good).kind()).isEqualTo(Kind.GOOD);
        assertThat(good.toString()).doesNotContain("AAACS1234K");

        var bad = identity(BusinessType.PRIVATE_LIMITED,
                List.of(gst(COMPANY + "0"), certificate("PAN AAACT9999K")), List.of());
        assertThat(fact("gstin", bad).kind()).isEqualTo(Kind.CONCERN);
        assertThat(fact("pan-same", bad).kind()).isEqualTo(Kind.CONCERN);
        assertThat(fact("gstin", identity(BusinessType.LLP, List.of(gst("no number")), List.of())).text())
                .contains("shows no GSTIN");
    }

    @Test
    void aPersonAlwaysHasToAskTheOfficialRegisters() {
        assertThat(identity(BusinessType.LLP, List.of(), List.of())).extracting(Fact::id)
                .containsExactly("official-registers");
    }

    // A4

    @Test
    void aSteadyAccountHasNoConcern() {
        var facts = CashFlow.facts(steady());
        assertThat(concerns(facts)).isEmpty();
        assertThat(fact("cash-totals", facts).text()).isEqualTo("Rs 6,00,000 (6 lakh) came in and Rs 4,80,000 (4.8 lakh) went out.");
        assertThat(fact("cash-months", facts)).isEqualTo(Fact.good("cash-months", "In the 4 full months, Rs 1,00,000 (1 lakh)"
                + " came in per month on average. The weakest was 2025-05 with Rs 1,00,000 (1 lakh), 100% of the average."));
        assertThat(fact("cash-balance", facts).kind()).isEqualTo(Kind.GOOD);
    }

    @Test
    void findsEachProblemInTheFigures() {
        var facts = CashFlow.facts(statement(50_000, 1, "04-05 500000", "05-05 -300000", "06-05 40000", "06-20 -400000!",
                "07-05 10000", "08-05 100000", "09-05 -90000"));
        assertThat(concerns(facts)).containsExactly("cash-shortfall", "cash-months", "cash-balance", "cash-bounced",
                "cash-largest");
        assertThat(fact("cash-shortfall", facts).text()).startsWith("Rs 1,40,000 (1.4 lakh) more went out");
        assertThat(fact("cash-balance", facts).text()).contains("on 3 days", "Rs 1,10,000 (1.1 lakh)");
    }

    @Test
    void aShortStatementIsNotComparedByMonth() {
        var facts = CashFlow.facts(statement(1000, 0, "04-01 10", "04-02 10", "04-03 10", "04-04 10", "05-05 10"));
        assertThat(fact("cash-months", facts).text()).contains("too short");
    }

    @Test
    void anExplanationMayNotHideInventOrDecide() {
        var agent = new CashFlowAgent();
        var input = new CashFlowAgent.Input(List.of(Fact.concern("low", "Overdrawn on 9 days."),
                Fact.good("steady", "Steady."), Fact.plain("period", "It covers 183 days.")));
        var raised = new Point("It was overdrawn on 9 days.", List.of("low"));
        assertThat(problems(agent, input, List.of(raised), "Overdrawn on 9 days.")).isEmpty();
        assertThat(problems(agent, input, List.of(), "Fine")).containsExactly("leaves out the concern low");
        assertThat(problems(agent, input, List.of(raised, new Point("Long.", List.of("period"))), "Fine"))
                .containsExactly("gives a finding that rests on details only");
        assertThat(problems(agent, input, List.of(raised), "We recommend this loan of Rs 70,000."))
                .hasSize(2);
    }

    // A5

    @Test
    void anHonestStatementGivesNoWarning() {
        var facts = FraudSignals.find(NOTHING_SHARED, Optional.of(steady()));
        assertThat(facts).extracting(Fact::id).containsExactly("signals-none");
        assertThat(facts.get(0).text()).contains("does not prove");
        assertThat(FraudSignals.find(NOTHING_SHARED, Optional.empty()).get(0).text()).contains("could not be checked");
    }

    @Test
    void reportsWhatIsSharedWithOtherApplicants() {
        List<UUID> one = List.of(UUID.randomUUID());
        assertThat(concerns(FraudSignals.find(new Reused(one, List.of(), List.of()), Optional.empty())))
                .containsExactly("signal-same-file");
        assertThat(concerns(FraudSignals.find(new Reused(List.of(), one, one), Optional.empty())))
                .containsExactly("signal-same-transactions", "signal-same-pan");
    }

    @Test
    void reportsLinesThatDoNotFitTheBalances() {
        var changed = new BankStatement(steady().entries(), 2, true);
        assertThat(concerns(FraudSignals.find(NOTHING_SHARED, Optional.of(changed)))).containsExactly("signal-balances");
    }

    @ParameterizedTest
    @CsvSource({ "05-13 -200000, true", "05-14 -200000, false", "05-12 -199999, false" })
    void reportsMoneyThatGoesStraightBack(String back, boolean found) {
        var statement = statement(500_000, 0, "04-05 300000", "05-10 200000", back, "06-05 100000", "07-05 -5000");
        assertThat(concerns(FraudSignals.find(NOTHING_SHARED, Optional.of(statement))).contains("signal-round-trip"))
                .isEqualTo(found);
    }

    @Test
    void oneRefundDoesNotExplainTwoPayments() {
        var statement = statement(500_000, 0, "04-05 350000", "05-10 50000", "05-10 50000", "05-11 -50000",
                "07-05 100000");
        assertThat(concerns(FraudSignals.find(NOTHING_SHARED, Optional.of(statement)))).isEmpty();
        var twice = statement(500_000, 0, "04-05 350000", "05-10 50000", "05-10 50000", "05-11 -50000",
                "05-11 -50000", "07-05 100000");
        assertThat(fact("signal-round-trip", FraudSignals.find(NOTHING_SHARED, Optional.of(twice))).text())
                .contains("Rs 1,00,000 (1 lakh) in 2 payments", "18.2%");
    }

    @Test
    void reportsMoneyThatComesInJustBeforeTheEnd() {
        var late = statement(100_000, 0, "04-05 50000", "05-05 50000", "06-05 -20000", "07-01 40000", "07-05 60000");
        assertThat(concerns(FraudSignals.find(NOTHING_SHARED, Optional.of(late)))).containsExactly("signal-late-money");
        var early = statement(100_000, 0, "04-05 90000", "05-05 90000", "06-05 -20000", "06-20 40000", "07-05 60000");
        assertThat(concerns(FraudSignals.find(NOTHING_SHARED, Optional.of(early)))).isEmpty();
    }

    private static List<String> problems(CashFlowAgent agent, CashFlowAgent.Input input, List<Point> findings,
            String summary) {
        return agent.problems(input, new CashFlowAgent.Output(findings, List.of(), summary));
    }

    /** Six months with 1,00,000 in and 80,000 out. */
    private static BankStatement steady() {
        return statement(200_000, 0, Stream.of("04", "05", "06", "07", "08", "09")
                .flatMap(month -> Stream.of(month + "-05 60000", month + "-12 40000", month + "-25 -80000"))
                .toArray(String[]::new));
    }

    /** Each entry is a month and day of 2025 and an amount, with "!" for a bounced payment. */
    private static BankStatement statement(long opening, int unexplained, String... lines) {
        List<Entry> entries = new ArrayList<>();
        BigDecimal balance = BigDecimal.valueOf(opening);
        for (String line : lines) {
            String[] parts = line.replace("!", "").split(" ");
            var amount = new BigDecimal(parts[1]);
            balance = balance.add(amount);
            entries.add(new Entry(LocalDate.parse(START.getYear() + "-" + parts[0]), amount, balance, line.endsWith("!")));
        }
        return new BankStatement(entries, unexplained, true);
    }

    private static List<Fact> identity(BusinessType type, List<Original> originals, List<DocumentReading> readings) {
        return BusinessIdentity.check(NAME, type, originals, readings);
    }

    private static Original bank(String text) {
        return new Original(DocumentKind.BANK_STATEMENT, List.of(text));
    }

    private static Original gst(String text) {
        return new Original(DocumentKind.GST_ANNUAL_RETURN, List.of(NAME, text));
    }

    private static Original certificate(String text) {
        return new Original(DocumentKind.REGISTRATION_CERTIFICATE, List.of(NAME, text));
    }

    private static Fact fact(String id, List<Fact> facts) {
        return facts.stream().filter(fact -> fact.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<String> concerns(List<Fact> facts) {
        return facts.stream().filter(Fact::isConcern).map(Fact::id).toList();
    }

    /** The check digit that belongs to the first 14 characters. */
    private static char lastOf(String text) {
        String start = text.substring(text.length() - 14);
        return "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".chars().mapToObj(digit -> (char) digit)
                .filter(digit -> TaxNumbers.hasValidCheckDigit(start + digit))
                .findFirst().orElseThrow();
    }

}
