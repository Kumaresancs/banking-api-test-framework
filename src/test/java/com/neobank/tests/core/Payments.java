package com.neobank.tests.core;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Test-data builder for payment requests. Values stay Objects so negative tests can send wrong types. */
public final class Payments {

    private final Map<String, Object> body = new LinkedHashMap<>();

    private Payments(String from, String to, Object amount) {
        body.put("fromAccount", from);
        body.put("toAccount", to);
        body.put("amount", amount);
        body.put("currency", "INR");
        body.put("reference", "Rent December");
    }

    public static Payments of(String from, String to, Object amount) {
        return new Payments(from, to, amount);
    }

    public Payments with(String field, Object value) {
        body.put(field, value);
        return this;
    }

    public Payments without(String field) {
        body.remove(field);
        return this;
    }

    public Map<String, Object> build() {
        return new LinkedHashMap<>(body);
    }

    public static String newKey() {
        return UUID.randomUUID().toString();
    }

    /** Exact decimal comparison for money; never doubles. */
    public static BigDecimal money(String value) {
        return new BigDecimal(value);
    }
}
