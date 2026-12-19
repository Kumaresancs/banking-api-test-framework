package com.neobank.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NeoBank Payments API v1: the system under test. Plain JDK HTTP server, no framework,
 * so the whole demo runs with one `mvn test`. Spec: openapi/neobank-payments.yaml
 */
public class NeoBankApiServer {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern ACCOUNT = Pattern.compile("^/v1/accounts/([A-Z0-9-]+)$");
    private static final Pattern BALANCE = Pattern.compile("^/v1/accounts/([A-Z0-9-]+)/balance$");
    private static final Pattern TXNS = Pattern.compile("^/v1/accounts/([A-Z0-9-]+)/transactions$");
    private static final Pattern PAYMENT = Pattern.compile("^/v1/payments/([A-Z0-9-]+)$");

    private final HttpServer server;
    private final Bank bank;
    private final Faults faults;

    private NeoBankApiServer(HttpServer server, Faults faults) {
        this.server = server;
        this.faults = faults;
        this.bank = new Bank(faults);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newFixedThreadPool(32));
    }

    /** Starts on the given port (0 = any free port). */
    public static NeoBankApiServer start(int port, Faults faults) throws IOException {
        NeoBankApiServer s = new NeoBankApiServer(HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0), faults);
        s.server.start();
        return s;
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0);
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        NeoBankApiServer s = start(port, Faults.fromSystemProperty());
        System.out.printf("NeoBank Payments API on http://localhost:%d (faults: %s)%n", s.port(), s.faults);
    }

    // ---- routing ----------------------------------------------------------------

    private void handle(HttpExchange ex) throws IOException {
        String traceId = UUID.randomUUID().toString();
        ex.getResponseHeaders().add("X-Trace-Id", traceId);
        try {
            route(ex, traceId);
        } catch (Bank.ApiException e) {
            problem(ex, e.status, e.code, e.getMessage(), traceId);
        } catch (com.fasterxml.jackson.core.JacksonException e) {
            String detail = faults.is(Faults.LEAK) ? e.toString() : "Request body is not valid JSON.";
            problem(ex, 400, "MALFORMED_JSON", detail, traceId);
        } catch (RuntimeException e) {
            String detail = faults.is(Faults.LEAK) ? e.toString() : "Unexpected error. Quote the trace id to support.";
            problem(ex, 500, "INTERNAL_ERROR", detail, traceId);
        } finally {
            ex.close();
        }
    }

    private void route(HttpExchange ex, String traceId) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();
        Matcher m;

        if (method.equals("POST") && path.equals("/v1/auth/token")) {
            Map<String, Object> body = body(ex);
            String token = bank.login(str(body.get("username")), str(body.get("password")));
            send(ex, 200, Map.of("access_token", token, "token_type", "Bearer", "expires_in", 900));
            return;
        }

        String customer = bank.customerForToken(ex.getRequestHeaders().getFirst("Authorization"));

        if (method.equals("GET") && path.equals("/v1/accounts")) {
            List<Map<String, Object>> items = bank.accountsOf(customer).stream().map(this::accountJson).toList();
            send(ex, 200, Map.of("items", items));
        } else if (method.equals("GET") && (m = ACCOUNT.matcher(path)).matches()) {
            send(ex, 200, accountJson(bank.ownedAccount(customer, m.group(1))));
        } else if (method.equals("GET") && (m = BALANCE.matcher(path)).matches()) {
            Bank.Account a = bank.ownedAccount(customer, m.group(1));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("accountId", a.id);
            out.put("currency", Bank.CURRENCY);
            out.put("availableBalance", amount(bank.balance(a)));
            send(ex, 200, out);
        } else if (method.equals("GET") && (m = TXNS.matcher(path)).matches()) {
            Bank.Account a = bank.ownedAccount(customer, m.group(1));
            Map<String, String> q = query(ex.getRequestURI());
            int page = intParam(q, "page", 0, 0, 10_000);
            int size = intParam(q, "size", 20, 1, 100);
            List<Bank.Transaction> all = bank.transactions(a.id);
            List<Map<String, Object>> items = all.stream().skip((long) page * size).limit(size).map(this::txnJson).toList();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("items", items);
            out.put("page", page);
            out.put("size", size);
            out.put("total", all.size());
            send(ex, 200, out);
        } else if (method.equals("POST") && path.equals("/v1/payments")) {
            Bank.PaymentResult r = bank.pay(customer, ex.getRequestHeaders().getFirst("Idempotency-Key"), body(ex));
            if (r.replayed()) ex.getResponseHeaders().add("Idempotent-Replayed", "true");
            send(ex, 201, paymentJson(r.payment()));
        } else if (method.equals("GET") && (m = PAYMENT.matcher(path)).matches()) {
            send(ex, 200, paymentJson(bank.payment(customer, m.group(1))));
        } else {
            throw new Bank.ApiException(404, "NOT_FOUND", "No such endpoint.");
        }
    }

    // ---- JSON shapes ----------------------------------------------------------------

    private Object amount(java.math.BigDecimal v) {
        return faults.is(Faults.SCHEMA) ? v.doubleValue() : Bank.money(v);
    }

    private Map<String, Object> accountJson(Bank.Account a) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("accountId", a.id);
        out.put("type", a.type);
        out.put("currency", Bank.CURRENCY);
        out.put("maskedNumber", "XXXXXXXX" + a.id.substring(a.id.length() - 4));
        return out;
    }

    private Map<String, Object> paymentJson(Bank.Payment p) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("paymentId", p.id());
        out.put("status", "COMPLETED");
        out.put("fromAccount", p.fromAccount());
        out.put("toAccount", p.toAccount());
        out.put("amount", amount(p.amount()));
        out.put("currency", Bank.CURRENCY);
        out.put("reference", p.reference());
        out.put("createdAt", p.createdAt().toString());
        return out;
    }

    private Map<String, Object> txnJson(Bank.Transaction t) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("transactionId", t.id());
        out.put("paymentId", t.paymentId());
        out.put("type", t.type());
        out.put("amount", amount(t.amount()));
        out.put("balanceAfter", amount(t.balanceAfter()));
        out.put("reference", t.reference());
        out.put("createdAt", t.createdAt().toString());
        return out;
    }

    // ---- plumbing ---------------------------------------------------------------------

    private static Map<String, Object> body(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            byte[] bytes = in.readAllBytes();
            if (bytes.length == 0) throw new Bank.ApiException(400, "VALIDATION_ERROR", "Request body is required.");
            Map<String, Object> m = JSON.readValue(bytes, new TypeReference<>() {});
            if (m == null) throw new Bank.ApiException(400, "VALIDATION_ERROR", "Request body must be a JSON object.");
            return m;
        }
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString();
    }

    private static Map<String, String> query(URI uri) {
        Map<String, String> out = new HashMap<>();
        if (uri.getRawQuery() == null) return out;
        for (String pair : uri.getRawQuery().split("&")) {
            String[] kv = pair.split("=", 2);
            out.put(kv[0], kv.length > 1 ? java.net.URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return out;
    }

    private static int intParam(Map<String, String> q, String name, int dflt, int min, int max) {
        String v = q.get(name);
        if (v == null) return dflt;
        try {
            int n = Integer.parseInt(v);
            if (n < min || n > max) throw new NumberFormatException();
            return n;
        } catch (NumberFormatException e) {
            throw new Bank.ApiException(400, "VALIDATION_ERROR", "'" + name + "' must be between " + min + " and " + max + ".");
        }
    }

    private static void send(HttpExchange ex, int status, Object body) throws IOException {
        write(ex, status, "application/json", JSON.writeValueAsBytes(body));
    }

    private static void problem(HttpExchange ex, int status, String code, String detail, String traceId) throws IOException {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", "https://api.neobank.test/problems/" + code.toLowerCase().replace('_', '-'));
        p.put("title", code.replace('_', ' '));
        p.put("status", status);
        p.put("code", code);
        p.put("detail", detail);
        p.put("traceId", traceId);
        write(ex, status, "application/problem+json", JSON.writeValueAsBytes(p));
    }

    private static void write(HttpExchange ex, int status, String type, byte[] bytes) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
