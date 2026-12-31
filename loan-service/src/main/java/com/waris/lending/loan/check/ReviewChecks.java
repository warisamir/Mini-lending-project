package com.waris.lending.loan.check;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import com.waris.lending.loan.application.LoanApplication;
import com.waris.lending.loan.document.BankStatement;
import com.waris.lending.loan.document.DocumentKind;
import com.waris.lending.loan.document.DocumentService;
import com.waris.lending.loan.document.DocumentService.Original;
import com.waris.lending.loan.document.DocumentService.Uploaded;
import com.waris.lending.loan.shared.Fact;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Runs the checks that need no model. Callers check access themselves. */
@Component
@RequiredArgsConstructor
public class ReviewChecks {

    /** @param related applications of other people that share a file, transactions or a PAN with this one */
    public record Findings(List<Fact> identity, List<Fact> cashFlow, List<Fact> signals, List<UUID> related) {

        public List<Fact> all() {
            return Stream.of(identity, cashFlow, signals).flatMap(List::stream).toList();
        }

    }

    private final DocumentService documents;

    public Findings run(LoanApplication application) {
        List<Original> originals = documents.originals(application.getId());
        var readings = documents.documents(application.getId()).stream().map(Uploaded::reading)
                .flatMap(Optional::stream).toList();
        List<Original> statements = originals.stream()
                .filter(original -> original.kind() == DocumentKind.BANK_STATEMENT).toList();
        Optional<BankStatement> newest = statements.stream().findFirst()
                .flatMap(original -> BankStatement.read(original.pages()));
        var reused = documents.reused(application.getId());
        return new Findings(
                BusinessIdentity.check(application.getBusinessName(), application.getBusinessType(), originals, readings),
                statements.isEmpty() ? List.of() : cashFlow(newest, statements.size()),
                FraudSignals.find(reused, newest),
                Stream.of(reused.file(), reused.transactions(), reused.pan()).flatMap(List::stream).distinct().toList());
    }

    private static List<Fact> cashFlow(Optional<BankStatement> newest, int statements) {
        List<Fact> facts = newest.map(CashFlow::facts).orElse(List.of(Fact.concern("cash-unread",
                "The transactions of the bank statement could not be followed by code, so a person must study them.")));
        return statements == 1 ? facts : Stream.concat(facts.stream(), Stream.of(Fact.plain("cash-newest",
                "Only the newest of " + statements + " bank statements is studied here."))).toList();
    }

}
