package com.waris.lending.loan.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The checks on the document agent's answers, without a database or model. */
class DocumentRulesTest {

    private final DocumentAgent agent = new DocumentAgent();

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "CLOSING_BALANCE   | 3,54,750.00      | 354750.00",
            "CLOSING_BALANCE   | Rs. 1,000/-      | 1000.00",
            "CLOSING_BALANCE   | 65,000.00 Dr     | -65000.00",
            "CLOSING_BALANCE   | -12.5            | -12.50",
            "CLOSING_BALANCE   | 1200000          | 1200000.00",
            "CLOSING_BALANCE   | 1.200.000        |",
            "CLOSING_BALANCE   | about 5 lakh     |",
            "PERIOD_START      | 03/04/2025       | 2025-04-03",
            "PERIOD_START      | 1-Apr-2025       | 2025-04-01",
            "PERIOD_START      | 12 MARCH 2018    | 2018-03-12",
            "PERIOD_START      | May 6, 2019      | 2019-05-06",
            "PERIOD_START      | 31/02/2025       |",
            "PERIOD_START      | April 2025       |",
            "FINANCIAL_YEAR    | F.Y. 2024-2025   | 2024-25",
            "FINANCIAL_YEAR    | 2024-26          |",
            "ACCOUNT_HOLDER    | PATEL  FOODS     | PATEL FOODS" })
    void javaWorksOutWhatAValueMeans(FieldName name, String text, String value) {
        assertThat(name.read(text).orElse(null)).isEqualTo(value);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "CLOSING_BALANCE | page-1 | Closing Balance : 900.00   | 900.00   | ",
            "CLOSING_BALANCE | page-1 | Closing Balance : 9,900.00 | 9,900.00 | not on the page",
            "CLOSING_BALANCE | page-2 | Closing Balance : 900.00   | 900.00   | not on the page",
            "CLOSING_BALANCE | page-1 | Closing Balance : 900.00   | 800.00   | not in its quote",
            "CLOSING_BALANCE | page-1 | Closing Balance : 900.00   | Closing  | wrong kind",
            "ANNUAL_TURNOVER | page-1 | Closing Balance : 900.00   | 900.00   | not asked for" })
    void aValueMustStandInTheDocument(FieldName name, String page, String quote, String value, String problem) {
        var input = agent.prepare(DocumentAgent.Input.of(DocumentKind.BANK_STATEMENT,
                List.of("Opening Balance : 100.00\nClosing   Balance : 900.00", "Page two")));
        List<DocumentAgent.Found> found = new ArrayList<>(List.of(new DocumentAgent.Found(name, page, quote, value)));
        DocumentKind.BANK_STATEMENT.fields().stream().filter(other -> other != name)
                .forEach(other -> found.add(new DocumentAgent.Found(other, "", "", "")));
        String problems = String.join("; ", agent.problems(input, new DocumentAgent.Output("notes", found)));
        if (problem == null) {
            assertThat(problems).isEmpty();
        } else {
            assertThat(problems).contains(problem);
        }
    }

    @Test
    void theAgentMustAnswerForEveryValue() {
        var input = agent.prepare(DocumentAgent.Input.of(DocumentKind.REGISTRATION_CERTIFICATE, List.of("text")));
        assertThat(agent.problems(input, new DocumentAgent.Output("notes", List.of())))
                .containsExactly("BUSINESS_NAME is left out", "REGISTRATION_DATE is left out");
    }

    @Test
    void anEmptyEntryForAnotherValueDoesNoHarm() {
        var input = agent.prepare(DocumentAgent.Input.of(DocumentKind.REGISTRATION_CERTIFICATE, List.of("text")));
        List<DocumentAgent.Found> all = Stream.of(FieldName.values())
                .map(name -> new DocumentAgent.Found(name, "", "", "")).toList();
        var output = new DocumentAgent.Output("notes", all);
        assertThat(agent.problems(input, output)).isEmpty();
        try (var validators = Validation.buildDefaultValidatorFactory()) {
            assertThat(validators.getValidator().validate(output)).isEmpty();
        }
    }

    @Test
    void longDocumentsAreShortenedAndNumbersMasked() {
        var pages = List.of("A/c 30211456789012 PAN ABCDE1234F", "two", "three", "", "x".repeat(9_000) + "END");
        var input = agent.prepare(DocumentAgent.Input.of(DocumentKind.BANK_STATEMENT, pages));
        assertThat(input.pages()).extracting(DocumentAgent.Page::id).containsExactly("page-1", "page-2", "page-5");
        assertThat(input.pages().get(0).text()).isEqualTo("A/c [NUMBER] PAN [PAN]");
        assertThat(input.pages().get(2).text()).endsWith("END").hasSizeLessThan(5_100);
    }

    @Test
    void figuresThatDoNotAddUpAreReported() {
        assertThat(statement("100.00", "50.00", "30.00", "120.00").warnings()).isEmpty();
        assertThat(statement("100.00", "50.00", "30.00", "900.00").warnings()).hasSize(1);
        assertThat(statement("100.00", "50.00", "30.00", "900.00").missing())
                .containsExactly(FieldName.ACCOUNT_HOLDER, FieldName.PERIOD_START, FieldName.PERIOD_END);
    }

    @Test
    void aStoredDocumentCannotBeReadWithoutItsKeyOrChanged() {
        var cipher = new DocumentCipher("ab".repeat(32));
        byte[] secret = "Closing Balance".getBytes();
        byte[] sealed = cipher.encrypt(secret, "doc-1");
        assertThat(new String(sealed)).doesNotContain("Closing");
        assertThat(cipher.decrypt(sealed, cipher.keyId(), "doc-1")).isEqualTo(secret);
        assertThatThrownBy(() -> cipher.decrypt(sealed, cipher.keyId(), "doc-2")).hasMessageContaining("decrypted");
        var other = new DocumentCipher("cd".repeat(32));
        assertThatThrownBy(() -> other.decrypt(sealed, cipher.keyId(), "doc-1")).hasMessageContaining("the key");
        sealed[sealed.length - 1] ^= 1;
        assertThatThrownBy(() -> cipher.decrypt(sealed, cipher.keyId(), "doc-1")).hasMessageContaining("decrypted");
        assertThatThrownBy(() -> new DocumentCipher("").keyId()).hasMessageContaining("DOCUMENT_KEY is missing");
        assertThatThrownBy(() -> new DocumentCipher("short")).hasMessageContaining("64 hexadecimal")
                .hasMessageNotContaining("short");
    }

    private static DocumentReading statement(String opening, String credits, String debits, String closing) {
        return new DocumentReading(DocumentKind.BANK_STATEMENT,
                List.of(field(FieldName.OPENING_BALANCE, opening), field(FieldName.TOTAL_CREDITS, credits),
                        field(FieldName.TOTAL_DEBITS, debits), field(FieldName.CLOSING_BALANCE, closing)));
    }

    private static DocumentField field(FieldName name, String value) {
        return new DocumentField(name, value, "page-1", value);
    }

}
