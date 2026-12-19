package com.neobank.tests.core;

/** Synthetic customers seeded in the test environment. Never real customer data. */
public enum TestUsers {
    /** Savings ACC-1001 (INR 10,00,000.00) and current ACC-1002 (INR 20,000.00). */
    PRIYA("priya", "Passw0rd!"),
    /** Savings ACC-2001 (INR 50,000.00). */
    ARJUN("arjun", "Arjun@123"),
    /** Savings ACC-3001 (INR 1,00,000.00), used for concurrency tests. */
    MEERA("meera", "Meera@123");

    public final String username;
    public final String password;

    TestUsers(String username, String password) {
        this.username = username;
        this.password = password;
    }

    public static final String PRIYA_SAVINGS = "ACC-1001";
    public static final String PRIYA_CURRENT = "ACC-1002";
    public static final String ARJUN_SAVINGS = "ACC-2001";
    public static final String MEERA_SAVINGS = "ACC-3001";
}
