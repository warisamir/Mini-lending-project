package com.waris.lending.platform.web;

/** What a signed-in person may do. Matches the role names in the access token. */
public enum Role {
    APPLICANT,
    /** Reviews applications and proposes decisions. */
    ANALYST,
    /** Confirms or returns proposed decisions. */
    APPROVER
}
