package com.waris.lending.loan.shared;

import com.fasterxml.jackson.annotation.JsonIgnore;

/** Something that Java found out about an application. */
public record Fact(String id, String text, Kind kind) {

    public enum Kind {
        /** Speaks for the business. A strength in the memo needs at least one. */
        GOOD,
        /** A detail, or only the applicant's own statement. */
        PLAIN,
        /** A problem that no summary may leave out. */
        CONCERN
    }

    public static Fact good(String id, String text) {
        return new Fact(id, text, Kind.GOOD);
    }

    public static Fact plain(String id, String text) {
        return new Fact(id, text, Kind.PLAIN);
    }

    public static Fact concern(String id, String text) {
        return new Fact(id, text, Kind.CONCERN);
    }

    /** Not in the JSON: {@code kind} already says it, and a model should not get it twice. */
    @JsonIgnore
    public boolean isConcern() {
        return kind == Kind.CONCERN;
    }

}
