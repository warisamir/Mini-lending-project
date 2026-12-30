package com.waris.lending.loan.memo;

/** Something that Java found out about an application. A concern is a fact that the memo may not leave out. */
record Fact(String id, String text, boolean concern) {
}
