package com.waris.lending.loan.servicing;

import static com.waris.lending.loan.ledger.Account.BANK;
import static com.waris.lending.loan.ledger.Account.FEE_INCOME;
import static com.waris.lending.loan.ledger.Account.INTEREST_INCOME;
import static com.waris.lending.loan.ledger.Account.LOAN_PRINCIPAL;
import static com.waris.lending.loan.ledger.Account.REFUND_PAYABLE;
import static com.waris.lending.loan.ledger.Account.TAX_PAYABLE;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import com.waris.lending.loan.ledger.Account;
import com.waris.lending.loan.ledger.Booking;
import com.waris.lending.loan.offer.RepaymentPlan.Instalment;
import com.waris.lending.loan.offer.RepaymentPlan.Received;
import com.waris.lending.loan.servicing.LoanService.LenderBook;
import com.waris.lending.loan.servicing.LoanService.Statement;
import com.waris.lending.loan.shared.AsText;
import com.waris.lending.platform.web.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
class LoanController {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final LoanService service;
    private final Clock clock;

    record AcceptRequest(@NotNull Long offerId,
            @AssertTrue(message = "must be true: read the key facts first") boolean keyFactsRead) {
    }

    record LoanView(UUID id, LoanStatus status, Instant acceptedAt) {

        static LoanView of(Loan loan) {
            return new LoanView(loan.getId(), loan.getStatus(), loan.getAcceptedAt());
        }

    }

    record InstalmentView(int number, LocalDate dueOn, @AsText BigDecimal principal, @AsText BigDecimal interest,
            @AsText BigDecimal amount, @AsText BigDecimal received, @AsText BigDecimal balanceAfter, boolean paid,
            boolean late) {

        static InstalmentView of(LoanSchedule.Row row, LocalDate today) {
            Received received = row.received();
            Instalment due = received.instalment();
            return new InstalmentView(due.number(), row.dueOn(), rupees(due.principal()), rupees(due.interest()),
                    rupees(due.total()), rupees(received.total()), rupees(row.balanceAfter()), received.isPaid(),
                    row.isLate(today));
        }

    }

    record StatementView(UUID id, String accountId, LoanStatus status, String currency, Instant acceptedAt, Instant disbursedAt,
            @AsText BigDecimal principalOutstanding, @AsText BigDecimal totalPaid, long daysPastDue,
            List<InstalmentView> instalments) {

        static StatementView of(Statement statement, LocalDate today) {
            Loan loan = statement.loan();
            return new StatementView(loan.getId(), idOf(statement.account()), loan.getStatus(), "INR",
                    loan.getAcceptedAt(), loan.getDisbursedAt(), rupees(statement.principalOutstanding()), rupees(statement.totalPaid()),
                    statement.schedule().daysPastDue(today),
                    statement.schedule().rows().stream().map(row -> InstalmentView.of(row, today)).toList());
        }

    }

    /** {@code amount} is what moved through the bank. The other amounts say what it was for. */
    record TransactionView(long id, String kind, String reference, Instant bookedAt, @AsText BigDecimal amount,
            @AsText BigDecimal principal, @AsText BigDecimal interest, @AsText BigDecimal fee, @AsText BigDecimal tax,
            @AsText BigDecimal overpaid) {

        static TransactionView of(Booking booking) {
            return new TransactionView(booking.id(), booking.kind(), booking.reference(), booking.bookedAt(),
                    size(booking, BANK), size(booking, LOAN_PRINCIPAL), size(booking, INTEREST_INCOME),
                    size(booking, FEE_INCOME), size(booking, TAX_PAYABLE), size(booking, REFUND_PAYABLE));
        }

        private static BigDecimal size(Booking booking, Account account) {
            return rupees(booking.change(account).abs());
        }

    }

    record ReceiptView(int number, LocalDate dueOn, @AsText BigDecimal principalDue, @AsText BigDecimal interestDue,
            @AsText BigDecimal principalReceived, @AsText BigDecimal interestReceived, @AsText BigDecimal stillDue,
            boolean late) {

        static ReceiptView of(LoanSchedule.Row row, LocalDate today) {
            Received received = row.received();
            Instalment due = received.instalment();
            return new ReceiptView(due.number(), row.dueOn(), rupees(due.principal()), rupees(due.interest()),
                    rupees(received.principal()), rupees(received.interest()),
                    rupees(due.total().subtract(received.total())), row.isLate(today));
        }

    }

    /** The totals come from the ledger, not from the plan. */
    record LenderView(String accountId, @AsText BigDecimal paidOut, @AsText BigDecimal received, @AsText BigDecimal principalOutstanding,
            @AsText BigDecimal interestEarned, @AsText BigDecimal feeEarned, @AsText BigDecimal taxToPay,
            @AsText BigDecimal owedToBorrower, List<ReceiptView> receipts) {

        static LenderView of(LenderBook book, LocalDate today) {
            return new LenderView(idOf(book.account()), bank(book, -1), bank(book, 1), total(book, LOAN_PRINCIPAL),
                    total(book, INTEREST_INCOME).negate(), total(book, FEE_INCOME).negate(),
                    total(book, TAX_PAYABLE).negate(), total(book, REFUND_PAYABLE).negate(),
                    book.schedule().rows().stream().map(row -> ReceiptView.of(row, today)).toList());
        }

        /** Money that left the bank (-1) or came in (1). */
        private static BigDecimal bank(LenderBook book, int sign) {
            return rupees(book.bookings().stream().map(booking -> booking.change(BANK))
                    .filter(change -> change.signum() == sign).reduce(BigDecimal.ZERO, BigDecimal::add).abs());
        }

        private static BigDecimal total(LenderBook book, Account account) {
            return rupees(book.bookings().stream().map(booking -> booking.change(account))
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
        }

    }

    record DueView(int number, LocalDate dueOn, @AsText BigDecimal principal, @AsText BigDecimal interest,
            @AsText BigDecimal amount) {
    }

    record AccountView(String accountId, AccountHolder holder, List<DueView> schedule) {

        static AccountView of(LoanAccount account) {
            return new AccountView(account.id(), account.holder(), account.schedule().stream().map(due -> {
                Instalment part = due.instalment();
                return new DueView(part.number(), due.on(), rupees(part.principal()), rupees(part.interest()),
                        rupees(part.total()));
            }).toList());
        }

    }

    @PostMapping("/applications/{id}/offer/accept")
    @ResponseStatus(HttpStatus.CREATED)
    LoanView accept(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
            @Valid @RequestBody AcceptRequest request) {
        return LoanView.of(service.accept(Actor.from(token), id, request.offerId()));
    }

    @GetMapping("/applications/{id}/loan")
    LoanView ofApplication(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return LoanView.of(service.ofApplication(Actor.from(token), id));
    }

    @GetMapping("/loans/{id}")
    StatementView statement(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return StatementView.of(service.statement(Actor.from(token), id), today());
    }

    @GetMapping("/loans/{id}/transactions")
    List<TransactionView> transactions(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return service.transactions(Actor.from(token), id).stream().map(TransactionView::of).toList();
    }

    @GetMapping("/loans/{id}/accounts")
    List<AccountView> accounts(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return service.accounts(Actor.from(token), id).stream().map(AccountView::of).toList();
    }

    @GetMapping("/loans/{id}/lender-schedule")
    LenderView lenderSchedule(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return LenderView.of(service.lenderBook(Actor.from(token), id), today());
    }

    @PostMapping("/loans/{id}/retry-disbursement")
    LoanView retryDisbursement(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return LoanView.of(service.retryDisbursement(Actor.from(token), id));
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(INDIA));
    }

    private static String idOf(LoanAccount account) {
        return account == null ? null : account.id();
    }

    private static BigDecimal rupees(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY);
    }

}
