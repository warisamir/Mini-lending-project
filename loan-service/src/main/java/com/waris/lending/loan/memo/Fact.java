package com.waris.lending.loan.memo;

/** Something that Java found out about an application. */
record Fact(String id, String text, Kind kind) {

    enum Kind {
        /** Speaks for the business. A strength in the memo needs at least one. */
        GOOD,
        /** A detail, or only the applicant's own statement. */
        PLAIN,
        /** A problem that the memo may not leave out. */
        CONCERN
    }

    boolean isConcern() {
        return kind == Kind.CONCERN;
    }

}
