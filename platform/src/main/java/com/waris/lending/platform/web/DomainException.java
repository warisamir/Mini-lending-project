package com.waris.lending.platform.web;

import org.springframework.http.HttpStatus;

/** A request that breaks a business rule. The message is shown to the caller, so it must not contain private data. */
public class DomainException extends RuntimeException {

    private final HttpStatus status;
    private final String slug;

    private DomainException(HttpStatus status, String slug, String message) {
        super(message);
        this.status = status;
        this.slug = slug;
    }

    public static DomainException notFound() {
        return notFound("Loan application not found");
    }

    public static DomainException notFound(String message) {
        return new DomainException(HttpStatus.NOT_FOUND, "not-found", message);
    }

    public static DomainException forbidden(String message) {
        return new DomainException(HttpStatus.FORBIDDEN, "forbidden", message);
    }

    public static DomainException conflict(String message) {
        return new DomainException(HttpStatus.CONFLICT, "conflict", message);
    }

    public static DomainException consentRequired(String message) {
        return new DomainException(HttpStatus.UNPROCESSABLE_CONTENT, "consent-required", message);
    }

    public static DomainException notEligible(String message) {
        return new DomainException(HttpStatus.UNPROCESSABLE_CONTENT, "not-eligible", message);
    }

    public static DomainException unreadable(String message) {
        return new DomainException(HttpStatus.UNPROCESSABLE_CONTENT, "unreadable", message);
    }

    public static DomainException unavailable(String message) {
        return new DomainException(HttpStatus.SERVICE_UNAVAILABLE, "unavailable", message);
    }

    public HttpStatus status() {
        return status;
    }

    public String slug() {
        return slug;
    }

}
