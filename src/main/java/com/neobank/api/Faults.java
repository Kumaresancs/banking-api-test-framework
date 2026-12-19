package com.neobank.api;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Fault injection for the API under test, used to prove the test suite catches real defects
 * (mutation testing for the tests). Enable with -Dneobank.bug=bola,race ...
 */
public final class Faults {
    /** Broken object-level authorisation: any customer can read any account or payment (OWASP API1). */
    public static final String BOLA = "bola";
    /** Replayed payments are booked again: double debit. */
    public static final String IDEMPOTENCY = "idempotency";
    /** Off-by-one: INR 200000.01 is accepted although the limit is 200000.00. */
    public static final String LIMIT = "limit";
    /** Check-then-act race: parallel payments can overdraw the account. */
    public static final String RACE = "race";
    /** Contract break: amounts returned as JSON numbers instead of strings. */
    public static final String SCHEMA = "schema";
    /** Error responses leak internal exception details. */
    public static final String LEAK = "leak";

    private final Set<String> enabled;

    public Faults(String spec) {
        this.enabled = spec == null ? Set.of()
                : Arrays.stream(spec.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }

    public static Faults fromSystemProperty() {
        return new Faults(System.getProperty("neobank.bug", ""));
    }

    public boolean is(String fault) {
        return enabled.contains(fault);
    }

    @Override
    public String toString() {
        return enabled.isEmpty() ? "none" : String.join(",", enabled);
    }
}
