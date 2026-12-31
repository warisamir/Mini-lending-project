package com.waris.lending.platform.event;

import java.util.UUID;

/** The borrower has the money. May arrive more than once. */
public record LoanDisbursed(UUID loanId) {
}
