package com.waris.lending.loan.servicing;

import static com.waris.lending.loan.ledger.Account.BANK;
import static com.waris.lending.loan.ledger.Account.FEE_INCOME;
import static com.waris.lending.loan.ledger.Account.INTEREST_INCOME;
import static com.waris.lending.loan.ledger.Account.LOAN_PRINCIPAL;
import static com.waris.lending.loan.ledger.Account.REFUND_PAYABLE;
import static com.waris.lending.loan.ledger.Account.TAX_PAYABLE;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.waris.lending.loan.application.LoanApplicationService;
import com.waris.lending.loan.audit.AuditAction;
import com.waris.lending.loan.audit.AuditLog;
import com.waris.lending.loan.ledger.Booking;
import com.waris.lending.loan.ledger.Ledger;
import com.waris.lending.loan.ledger.Posting;
import com.waris.lending.loan.offer.LoanOffer;
import com.waris.lending.loan.offer.OfferService;
import com.waris.lending.loan.offer.RepaymentPlan.Split;
import com.waris.lending.platform.event.LoanDisbursed;
import com.waris.lending.platform.event.Outbox;
import com.waris.lending.platform.event.PaymentSettled;
import com.waris.lending.platform.event.PayoutRequested;
import com.waris.lending.platform.event.Topics;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import com.waris.lending.platform.web.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A loan from acceptance to closure. */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoanService {

    private static final Actor PAYMENTS = new Actor("system:payments", Set.of());

    private final LoanRepository loans;
    private final OfferService offers;
    private final LoanApplicationService applications;
    private final LoanAccounts accounts;
    private final Ledger ledger;
    private final Outbox outbox;
    private final AuditLog audit;
    private final Clock clock;

    /** The account is null until the schedule is made. */
    record Statement(Loan loan, LoanAccount account, LoanSchedule schedule, BigDecimal principalOutstanding, BigDecimal totalPaid) {
    }

    /** The loan from the lender's side: what should arrive, and every booking so far. */
    record LenderBook(LoanAccount account, LoanSchedule schedule, List<Booking> bookings) {
    }

    /** The borrower names the offer they read. Acceptance starts the payout. */
    @Transactional
    public Loan accept(Actor actor, UUID applicationId, long offerId) {
        var application = applications.getOwnForAcceptance(actor, applicationId);
        LoanOffer offer = offers.requireOpen(applicationId, offerId);
        if (loans.findByApplicationId(applicationId).isPresent()) {
            throw DomainException.conflict("The offer is already accepted");
        }
        audit.record(applicationId, actor, AuditAction.OFFER_ACCEPTED, application.getStatus(),
                application.getStatus());
        Loan loan = loans.save(new Loan(offer, actor.id(), clock.instant()));
        requestPayout(loan, offer);
        return loan;
    }

    @Transactional
    public Loan retryDisbursement(Actor actor, UUID loanId) {
        actor.require(Role.APPROVER);
        Loan loan = lock(loanId);
        LoanStatus before = loan.getStatus();
        loan.retryDisbursement();
        requestPayout(loan, offers.forApplication(loan.getApplicationId()));
        audit.record(loan.getApplicationId(), actor, AuditAction.PAYOUT_RETRIED, before, loan.getStatus());
        return loan;
    }

    @Transactional(readOnly = true)
    public Statement statement(Actor actor, UUID loanId) {
        Loan loan = visible(actor, loanId);
        BigDecimal totalPaid = totalPaid(loan);
        LoanAccount account = accounts.of(loanId).get(AccountHolder.BORROWER);
        return new Statement(loan, account, LoanSchedule.of(account, totalPaid),
                ledger.balance(loanId, LOAN_PRINCIPAL), totalPaid);
    }

    /** The money that moved on a loan, newest first. */
    @Transactional(readOnly = true)
    public List<Booking> transactions(Actor actor, UUID loanId) {
        return ledger.bookings(visible(actor, loanId).getId());
    }

    @Transactional(readOnly = true)
    public LenderBook lenderBook(Actor actor, UUID loanId) {
        if (!actor.isStaff()) {
            throw DomainException.forbidden("Only staff can see the lender's schedule");
        }
        Loan loan = visible(actor, loanId);
        LoanAccount account = accounts.of(loanId).get(AccountHolder.LENDER);
        return new LenderBook(account, LoanSchedule.of(account, totalPaid(loan)), ledger.bookings(loanId));
    }

    /** The accounts of a loan with their schedules. The borrower sees only their own. */
    @Transactional(readOnly = true)
    public List<LoanAccount> accounts(Actor actor, UUID loanId) {
        return accounts.of(visible(actor, loanId).getId()).values().stream()
                .filter(account -> actor.isStaff() || account.holder() == AccountHolder.BORROWER).toList();
    }

    /** Opens the accounts of a paid-out loan and stores their schedules. A repeated event changes nothing. */
    @Transactional
    public void openAccounts(UUID loanId) {
        Loan loan = lock(loanId);
        if (loan.getDisbursedAt() == null) {
            throw new IllegalStateException("Loan " + loanId + " is not paid out");
        }
        if (!accounts.of(loanId).isEmpty()) {
            return;
        }
        accounts.open(loan, offers.forApplication(loan.getApplicationId()).plan());
        audit(loan, AuditAction.SCHEDULE_CREATED, loan.getStatus());
    }

    /** The loan that came from an application, for its borrower and for staff. */
    @Transactional(readOnly = true)
    public Loan ofApplication(Actor actor, UUID applicationId) {
        applications.get(actor, applicationId);
        return loans.findByApplicationId(applicationId)
                .orElseThrow(() -> DomainException.notFound("This application has no loan"));
    }

    /** Books a payment result. A repeated event changes nothing. */
    @Transactional
    public void settle(PaymentSettled payment) {
        Loan loan = lock(payment.loanId());
        LoanOffer offer = offers.forApplication(loan.getApplicationId());
        switch (payment.kind()) {
            case PAYOUT -> settlePayout(loan, offer, payment);
            case REPAYMENT -> {
                if (payment.succeeded()) {
                    bookRepayment(loan, offer, payment);
                }
            }
        }
    }

    private void settlePayout(Loan loan, LoanOffer offer, PaymentSettled payment) {
        if (!payment.paymentId().equals(loan.getPayoutId()) || loan.getStatus() != LoanStatus.AWAITING_DISBURSEMENT) {
            log.info("Ignored a repeated result of payout {}", payment.paymentId());
            return;
        }
        if (!payment.succeeded()) {
            loan.disbursementFailed();
            audit(loan, AuditAction.PAYOUT_FAILED, LoanStatus.AWAITING_DISBURSEMENT);
            return;
        }
        if (payment.amount().compareTo(offer.getNetDisbursed()) != 0) {
            throw new IllegalStateException("Payout " + payment.paymentId() + " has the wrong amount");
        }
        ledger.post(loan.getId(), "DISBURSEMENT", reference(payment),
                List.of(Posting.debit(LOAN_PRINCIPAL, offer.getPrincipal()),
                        Posting.credit(BANK, offer.getNetDisbursed()),
                        Posting.credit(FEE_INCOME, offer.getProcessingFee()),
                        Posting.credit(TAX_PAYABLE, offer.getFeeTax())));
        loan.disbursed(clock.instant());
        audit(loan, AuditAction.LOAN_DISBURSED, LoanStatus.AWAITING_DISBURSEMENT);
        outbox.add(Topics.LOAN_DISBURSED, loan.getId(), new LoanDisbursed(loan.getId()));
    }

    private void bookRepayment(Loan loan, LoanOffer offer, PaymentSettled payment) {
        LoanStatus before = loan.getStatus();
        if (before != LoanStatus.ACTIVE && before != LoanStatus.CLOSED) {
            throw new IllegalStateException("Repayment " + payment.paymentId() + " came before the payout");
        }
        BigDecimal paidBefore = totalPaid(loan);
        Split earlier = offer.plan().split(paidBefore);
        Split now = offer.plan().split(paidBefore.add(payment.amount()));
        boolean booked = ledger.post(loan.getId(), "REPAYMENT", reference(payment),
                List.of(Posting.debit(BANK, payment.amount()),
                        Posting.credit(INTEREST_INCOME, now.interest().subtract(earlier.interest())),
                        Posting.credit(LOAN_PRINCIPAL, now.principal().subtract(earlier.principal())),
                        Posting.credit(REFUND_PAYABLE, now.excess().subtract(earlier.excess()))));
        if (!booked) {
            return;
        }
        if (before == LoanStatus.ACTIVE && now.principal().compareTo(offer.getPrincipal()) == 0) {
            loan.close();
        }
        audit(loan, AuditAction.REPAYMENT_RECEIVED, before);
    }

    private Loan visible(Actor actor, UUID loanId) {
        return loans.findById(loanId)
                .filter(found -> actor.isStaff() || found.getBorrowerId().equals(actor.id()))
                .orElseThrow(() -> DomainException.notFound("Loan not found"));
    }

    /** Everything the borrower has paid, from the ledger. */
    private BigDecimal totalPaid(Loan loan) {
        if (loan.getDisbursedAt() == null) {
            return BigDecimal.ZERO;
        }
        LoanOffer offer = offers.forApplication(loan.getApplicationId());
        return ledger.balance(loan.getId(), BANK).add(offer.getNetDisbursed());
    }

    private void requestPayout(Loan loan, LoanOffer offer) {
        outbox.add(Topics.PAYOUT_REQUESTED, loan.getId(), new PayoutRequested(loan.getPayoutId(), loan.getId(),
                loan.getBorrowerId(), offer.getNetDisbursed()));
    }

    private Loan lock(UUID loanId) {
        return loans.findAndLock(loanId).orElseThrow(() -> DomainException.notFound("Loan not found"));
    }

    private void audit(Loan loan, AuditAction action, LoanStatus before) {
        audit.record(loan.getApplicationId(), PAYMENTS, action, before, loan.getStatus());
    }

    private static String reference(PaymentSettled payment) {
        return "payment:" + payment.paymentId();
    }

}
