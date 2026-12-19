package com.neobank.api;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory core banking for the NeoBank Payments API (the system under test).
 * Money is always BigDecimal with 2 decimals; amounts travel as strings on the wire.
 */
public class Bank {

    public static final BigDecimal PER_TRANSACTION_LIMIT = new BigDecimal("200000.00");
    public static final BigDecimal DAILY_LIMIT = new BigDecimal("500000.00");
    public static final String CURRENCY = "INR";

    public record Customer(String id, String username, String password, String name) {}

    public static final class Account {
        final String id;
        final String customerId;
        final String type;
        BigDecimal balance;

        Account(String id, String customerId, String type, String balance) {
            this.id = id;
            this.customerId = customerId;
            this.type = type;
            this.balance = new BigDecimal(balance);
        }
    }

    public record Payment(String id, String customerId, String fromAccount, String toAccount, BigDecimal amount,
                          String reference, Instant createdAt) {}

    public record Transaction(String id, String accountId, String paymentId, String type, BigDecimal amount,
                              BigDecimal balanceAfter, String reference, Instant createdAt) {}

    record IdempotencyRecord(String requestFingerprint, Payment payment) {}

    /** Thrown for any business-rule rejection; mapped to an RFC 7807 problem response. */
    public static final class ApiException extends RuntimeException {
        final int status;
        final String code;

        public ApiException(int status, String code, String detail) {
            super(detail);
            this.status = status;
            this.code = code;
        }
    }

    private final Faults faults;
    private final Map<String, Customer> customersByUsername = new LinkedHashMap<>();
    private final Map<String, Account> accounts = new LinkedHashMap<>();
    private final Map<String, Payment> payments = new ConcurrentHashMap<>();
    private final List<Transaction> ledger = new ArrayList<>();
    private final Map<String, IdempotencyRecord> idempotency = new ConcurrentHashMap<>();
    private final Map<String, String> tokens = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    public Bank(Faults faults) {
        this.faults = faults;
        addCustomer(new Customer("CUST-1", "priya", "Passw0rd!", "Priya Raman"));
        addCustomer(new Customer("CUST-2", "arjun", "Arjun@123", "Arjun Mehta"));
        addCustomer(new Customer("CUST-3", "meera", "Meera@123", "Meera Iyer"));
        addAccount(new Account("ACC-1001", "CUST-1", "SAVINGS", "1000000.00"));
        addAccount(new Account("ACC-1002", "CUST-1", "CURRENT", "20000.00"));
        addAccount(new Account("ACC-2001", "CUST-2", "SAVINGS", "50000.00"));
        addAccount(new Account("ACC-3001", "CUST-3", "SAVINGS", "100000.00"));
    }

    private void addCustomer(Customer c) {
        customersByUsername.put(c.username(), c);
    }

    private void addAccount(Account a) {
        accounts.put(a.id, a);
    }

    // ---- auth ---------------------------------------------------------------

    public String login(String username, String password) {
        Customer c = customersByUsername.get(username);
        if (c == null || !c.password().equals(password)) {
            throw new ApiException(401, "INVALID_CREDENTIALS", "Username or password is incorrect.");
        }
        String token = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        tokens.put(token, c.id());
        return token;
    }

    public String customerForToken(String bearer) {
        if (bearer == null || !bearer.startsWith("Bearer ")) {
            throw new ApiException(401, "UNAUTHENTICATED", "A valid bearer token is required.");
        }
        String customerId = tokens.get(bearer.substring(7).trim());
        if (customerId == null) {
            throw new ApiException(401, "UNAUTHENTICATED", "A valid bearer token is required.");
        }
        return customerId;
    }

    // ---- accounts -------------------------------------------------------------

    public List<Account> accountsOf(String customerId) {
        synchronized (lock) {
            return accounts.values().stream().filter(a -> a.customerId.equals(customerId)).toList();
        }
    }

    /** Ownership check. Returns 404 (not 403) for other customers' accounts so ids cannot be enumerated. */
    public Account ownedAccount(String customerId, String accountId) {
        Account a = accounts.get(accountId);
        boolean visible = a != null && (a.customerId.equals(customerId) || faults.is(Faults.BOLA));
        if (!visible) throw new ApiException(404, "ACCOUNT_NOT_FOUND", "Account not found.");
        return a;
    }

    public BigDecimal balance(Account a) {
        synchronized (lock) {
            return a.balance;
        }
    }

    public List<Transaction> transactions(String accountId) {
        synchronized (lock) {
            return ledger.stream().filter(t -> t.accountId().equals(accountId)).toList();
        }
    }

    // ---- payments -------------------------------------------------------------

    public record PaymentResult(Payment payment, boolean replayed) {}

    public PaymentResult pay(String customerId, String idempotencyKey, Map<String, Object> body) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ApiException(400, "IDEMPOTENCY_KEY_REQUIRED", "The Idempotency-Key header is required.");
        }
        String fingerprint = customerId + "|" + new java.util.TreeMap<>(body);
        String scopedKey = customerId + ":" + idempotencyKey;

        if (!faults.is(Faults.IDEMPOTENCY)) {
            IdempotencyRecord previous = idempotency.get(scopedKey);
            if (previous != null) {
                if (!previous.requestFingerprint().equals(fingerprint)) {
                    throw new ApiException(409, "IDEMPOTENCY_CONFLICT",
                            "This Idempotency-Key was already used with a different request.");
                }
                return new PaymentResult(previous.payment(), true);
            }
        }

        String from = requiredString(body, "fromAccount");
        String to = requiredString(body, "toAccount");
        String currency = requiredString(body, "currency");
        String reference = body.get("reference") == null ? "" : body.get("reference").toString();
        BigDecimal amount = parseAmount(body.get("amount"));

        if (!CURRENCY.equals(currency)) throw new ApiException(422, "UNSUPPORTED_CURRENCY", "Only INR is supported.");
        if (reference.length() > 35) throw new ApiException(422, "INVALID_REFERENCE", "Reference can be at most 35 characters.");
        Account source = ownedAccount(customerId, from);
        if (from.equals(to)) throw new ApiException(422, "SAME_ACCOUNT", "Source and destination must differ.");
        Account target = accounts.get(to);
        if (target == null) throw new ApiException(422, "BENEFICIARY_NOT_FOUND", "Destination account does not exist.");

        BigDecimal limit = faults.is(Faults.LIMIT) ? PER_TRANSACTION_LIMIT.add(new BigDecimal("0.01")) : PER_TRANSACTION_LIMIT;
        if (amount.compareTo(limit) > 0) {
            throw new ApiException(422, "PER_TRANSACTION_LIMIT_EXCEEDED", "Maximum per payment is INR 200000.00.");
        }

        if (faults.is(Faults.RACE)) {
            return new PaymentResult(transferUnsafe(customerId, scopedKey, fingerprint, source, target, amount, reference), false);
        }
        synchronized (lock) {
            return new PaymentResult(transfer(customerId, scopedKey, fingerprint, source, target, amount, reference), false);
        }
    }

    private Payment transfer(String customerId, String scopedKey, String fingerprint, Account source, Account target,
                             BigDecimal amount, String reference) {
        if (!faults.is(Faults.IDEMPOTENCY)) {
            IdempotencyRecord previous = idempotency.get(scopedKey); // re-check inside the lock (concurrent replays)
            if (previous != null) return previous.payment();
        }
        BigDecimal spentToday = ledger.stream()
                .filter(t -> t.accountId().equals(source.id) && t.type().equals("DEBIT"))
                .filter(t -> LocalDate.ofInstant(t.createdAt(), ZoneId.of("Asia/Kolkata")).equals(LocalDate.now(ZoneId.of("Asia/Kolkata"))))
                .map(Transaction::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (spentToday.add(amount).compareTo(DAILY_LIMIT) > 0) {
            throw new ApiException(422, "DAILY_LIMIT_EXCEEDED", "Daily payment limit of INR 500000.00 reached.");
        }
        if (source.balance.compareTo(amount) < 0) {
            throw new ApiException(422, "INSUFFICIENT_FUNDS", "Insufficient funds in the source account.");
        }
        return book(customerId, scopedKey, fingerprint, source, target, amount, reference);
    }

    /** Fault-injected variant: check-then-act without a lock, so parallel payments can overdraw. */
    private Payment transferUnsafe(String customerId, String scopedKey, String fingerprint, Account source, Account target,
                                   BigDecimal amount, String reference) {
        if (source.balance.compareTo(amount) < 0) {
            throw new ApiException(422, "INSUFFICIENT_FUNDS", "Insufficient funds in the source account.");
        }
        try {
            Thread.sleep(25);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        synchronized (lock) {
            return book(customerId, scopedKey, fingerprint, source, target, amount, reference);
        }
    }

    private Payment book(String customerId, String scopedKey, String fingerprint, Account source, Account target,
                         BigDecimal amount, String reference) {
        Instant now = Instant.now();
        Payment p = new Payment("PAY-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), customerId,
                source.id, target.id, amount, reference, now);
        source.balance = source.balance.subtract(amount);
        target.balance = target.balance.add(amount);
        ledger.add(new Transaction("TXN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), source.id, p.id(),
                "DEBIT", amount, source.balance, reference, now));
        ledger.add(new Transaction("TXN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), target.id, p.id(),
                "CREDIT", amount, target.balance, reference, now));
        payments.put(p.id(), p);
        idempotency.put(scopedKey, new IdempotencyRecord(fingerprint, p));
        return p;
    }

    public Payment payment(String customerId, String paymentId) {
        Payment p = payments.get(paymentId);
        if (p == null || (!p.customerId().equals(customerId) && !faults.is(Faults.BOLA))) {
            throw new ApiException(404, "PAYMENT_NOT_FOUND", "Payment not found.");
        }
        return p;
    }

    // ---- validation helpers ---------------------------------------------------------

    private static String requiredString(Map<String, Object> body, String field) {
        Object v = body.get(field);
        if (!(v instanceof String s) || s.isBlank()) {
            throw new ApiException(400, "VALIDATION_ERROR", "Field '" + field + "' is required and must be a string.");
        }
        return s;
    }

    static BigDecimal parseAmount(Object raw) {
        if (!(raw instanceof String s) || !s.matches("\\d{1,12}(\\.\\d{1,2})?")) {
            throw new ApiException(400, "INVALID_AMOUNT",
                    "Amount must be a positive decimal string with at most 2 decimal places, e.g. \"1500.00\".");
        }
        BigDecimal amount = new BigDecimal(s).setScale(2, RoundingMode.UNNECESSARY);
        if (amount.signum() <= 0) throw new ApiException(400, "INVALID_AMOUNT", "Amount must be greater than zero.");
        return amount;
    }

    public static String money(BigDecimal v) {
        return Objects.requireNonNull(v).setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    public Optional<Account> rawAccount(String id) {
        return Optional.ofNullable(accounts.get(id));
    }
}
