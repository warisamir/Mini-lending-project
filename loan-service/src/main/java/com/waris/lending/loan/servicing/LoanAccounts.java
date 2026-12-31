package com.waris.lending.loan.servicing;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.waris.lending.loan.offer.RepaymentPlan;
import com.waris.lending.loan.offer.RepaymentPlan.Instalment;
import com.waris.lending.loan.servicing.LoanAccount.Due;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Stores the accounts and schedules of paid-out loans. They are written once and never changed. */
@Component
@RequiredArgsConstructor
class LoanAccounts {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final JdbcClient jdbc;
    private final Clock clock;

    /** The first instalment is due one month after the payout. The caller holds the lock on the loan. */
    @Transactional(propagation = Propagation.MANDATORY)
    void open(Loan loan, RepaymentPlan plan) {
        long number = jdbc.sql("SELECT nextval('loan_account_number')").query(Long.class).single();
        LocalDate paidOutOn = LocalDate.ofInstant(loan.getDisbursedAt(), INDIA);
        for (AccountHolder holder : AccountHolder.values()) {
            String accountId = holder.accountId(number);
            jdbc.sql("INSERT INTO loan_account (id, loan_id, holder, created_at) VALUES (?, ?, ?, ?)")
                    .params(accountId, loan.getId(), holder.name(), Timestamp.from(clock.instant())).update();
            for (Instalment whole : plan.instalments()) {
                Instalment share = holder.share(whole);
                jdbc.sql("""
                        INSERT INTO repayment_schedule (account_id, number, due_on, principal, interest)
                        VALUES (?, ?, ?, ?, ?)""")
                        .params(accountId, share.number(), Date.valueOf(paidOutOn.plusMonths(share.number())),
                                share.principal(), share.interest()).update();
            }
        }
    }

    /** Empty until the schedules are made, shortly after the payout. */
    @Transactional(readOnly = true)
    public Map<AccountHolder, LoanAccount> of(UUID loanId) {
        Map<AccountHolder, LoanAccount> accounts = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT a.id, a.holder, s.number, s.due_on, s.principal, s.interest
                FROM loan_account a JOIN repayment_schedule s ON s.account_id = a.id
                WHERE a.loan_id = ? ORDER BY a.id, s.number""")
                .param(loanId).query(row -> {
                    AccountHolder holder = AccountHolder.valueOf(row.getString("holder"));
                    LoanAccount account = accounts.get(holder);
                    if (account == null) {
                        account = new LoanAccount(row.getString("id"), holder, new ArrayList<>());
                        accounts.put(holder, account);
                    }
                    account.schedule().add(new Due(row.getObject("due_on", LocalDate.class), new Instalment(
                            row.getInt("number"), row.getBigDecimal("principal"), row.getBigDecimal("interest"))));
                });
        return accounts;
    }

}
