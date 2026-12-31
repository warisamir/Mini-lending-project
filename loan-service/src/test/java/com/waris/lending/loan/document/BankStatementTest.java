package com.waris.lending.loan.document;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BankStatementTest {

    private static final String STATEMENT = """
            Account No : 30211456789012
            Opening Balance : 1,20,000.00
            Date Particulars Debit Credit Balance
            01/04/2025 UPI/9876543210/RENT 20,000.00 1,00,000.00
            03/04/2025 NEFT ACME TRADERS 50,000.00 1,50,000.00
            continued description 12.00
            05/04/2025 CHQ 001234 RETURNED INSUFFICIENT FUNDS 10,000.00 1,40,000.00
            07/04/2025 LOAN EMI 1,60,000.00 20,000.00 Dr
            09/04/2025 CASH DEPOSIT 45,000.00 25,000.00 Cr
            Closing Balance : 25,000.00""";

    @Test
    void readsTransactionsWithTheirDirectionFromTheBalances() {
        BankStatement statement = read(STATEMENT);
        assertThat(amounts(statement)).containsExactly("-20000.00", "50000.00", "-10000.00", "-160000.00", "45000.00");
        assertThat(statement.entries().get(3).balance()).isEqualTo("-20000.00");
        assertThat(statement.entries()).extracting(BankStatement.Entry::bounced)
                .containsExactly(false, false, true, false, false);
        assertThat(statement.unexplained()).isZero();
        assertThat(statement.openingKnown()).isTrue();
    }

    @Test
    void readsTheNewestFirstOrderToo() {
        List<String> lines = STATEMENT.lines().collect(Collectors.toList());
        Collections.reverse(lines);
        assertThat(read(String.join("\n", lines))).isEqualTo(read(STATEMENT));
    }

    @Test
    void withoutAnOpeningBalanceTheFirstLineOnlyStartsTheCount() {
        BankStatement statement = read(STATEMENT.replace("Opening Balance : 1,20,000.00", "")
                + "\n10/04/2025 FEE 5,000.00 20,000.00");
        assertThat(statement.openingKnown()).isFalse();
        assertThat(statement.entries()).hasSize(5);
        assertThat(statement.unexplained()).isZero();
    }

    @Test
    void aChangedAmountNoLongerFitsTheBalances() {
        BankStatement statement = read(STATEMENT.replace("ACME TRADERS 50,000.00", "ACME TRADERS 90,000.00")
                + "\n10/04/2025 FEE 5,000.00 20,000.00");
        assertThat(statement.unexplained()).isEqualTo(1);
        assertThat(amounts(statement)).doesNotContain("90000.00", "50000.00");
    }

    @Test
    void whatCannotBeFollowedIsLeftToAPerson() {
        assertThat(BankStatement.read(List.of())).isEmpty();
        assertThat(BankStatement.read(List.of("Total Credits : 30,75,250.00"))).isEmpty();
        assertThat(BankStatement.read(List.of(STATEMENT.replaceAll("(?m) \\d[\\d,]*\\.00( Dr| Cr)?$", " 7.00"))))
                .isEmpty();
    }

    @ParameterizedTest
    @CsvSource({ "1/4/25", "01-Apr-2025", "01 Apr 25", "2025-04-01", "01.04.2025" })
    void understandsTheUsualDates(String date) {
        String lines = STATEMENT.replace("01/04/2025", date);
        assertThat(read(lines).entries().get(0).date()).isEqualTo("2025-04-01");
    }

    @ParameterizedTest
    @CsvSource({ "27AAPFU0939F1ZV, true", "27AAPFU0939F1ZW, false", "27AAPFU0993F1ZV, false" })
    void checksTheLastCharacterOfAGstin(String gstin, boolean valid) {
        assertThat(TaxNumbers.hasValidCheckDigit(gstin)).isEqualTo(valid);
    }

    @Test
    void takesThePanOfTheBusinessFromTheGstin() {
        assertThat(TaxNumbers.in("GSTIN 27aapfu0939f1zv, partner ABCPK1234L").businessPans())
                .containsExactly("AAPFU0939F");
        assertThat(TaxNumbers.in("PAN AAACS1234K").businessPans()).containsExactly("AAACS1234K");
        assertThat(TaxNumbers.in("ABCPK1234L and ABCPK1234M").businessPans()).isEmpty();
    }

    private static BankStatement read(String text) {
        return BankStatement.read(List.of(text)).orElseThrow();
    }

    private static List<String> amounts(BankStatement statement) {
        return statement.entries().stream().map(BankStatement.Entry::amount).map(BigDecimal::toPlainString).toList();
    }

}
