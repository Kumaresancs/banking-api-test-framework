package com.neobank.tests.core;

import com.neobank.tests.coverage.ApiCoverageFilter;
import io.restassured.RestAssured;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.config.LogConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.filter.log.LogDetail;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.lessThan;

/**
 * One typed method per API operation. Tests never build URLs or headers themselves,
 * so a contract change is fixed in one place.
 */
public class ApiClient {

    /** Response-time budget applied to every call (customer-facing SLA for this API). */
    public static final long SLA_MS = 2_000;

    private final RequestSpecification base;

    public ApiClient(String baseUri) {
        RestAssuredConfig config = RestAssured.config()
                // Never print secrets: bearer tokens and idempotency keys are masked in logs.
                .logConfig(LogConfig.logConfig()
                        .blacklistHeader("Authorization", "Idempotency-Key")
                        .enableLoggingOfRequestAndResponseIfValidationFails(LogDetail.ALL));
        this.base = new RequestSpecBuilder()
                .setBaseUri(baseUri)
                .setContentType(ContentType.JSON)
                .setAccept(ContentType.JSON)
                .setConfig(config)
                .addFilter(ApiCoverageFilter.INSTANCE)
                .build();
    }

    private RequestSpecification req() {
        return RestAssured.given().spec(base);
    }

    private RequestSpecification auth(String token) {
        RequestSpecification r = req();
        return token == null ? r : r.header("Authorization", "Bearer " + token);
    }

    private static Response withinSla(Response r) {
        r.then().time(lessThan(SLA_MS), TimeUnit.MILLISECONDS);
        return r;
    }

    // ---- operations --------------------------------------------------------------

    public Response token(String username, String password) {
        return withinSla(req().body(Map.of("username", username, "password", password)).post("/v1/auth/token"));
    }

    public String login(TestUsers user) {
        return token(user.username, user.password).then().statusCode(200).extract().path("access_token");
    }

    public Response accounts(String token) {
        return withinSla(auth(token).get("/v1/accounts"));
    }

    public Response account(String token, String accountId) {
        return withinSla(auth(token).get("/v1/accounts/{id}", accountId));
    }

    public Response balance(String token, String accountId) {
        return withinSla(auth(token).get("/v1/accounts/{id}/balance", accountId));
    }

    public Response transactions(String token, String accountId, Map<String, ?> query) {
        return withinSla(auth(token).queryParams(query).get("/v1/accounts/{id}/transactions", accountId));
    }

    public Response pay(String token, String idempotencyKey, Map<String, ?> body) {
        RequestSpecification r = auth(token).body(body);
        if (idempotencyKey != null) r = r.header("Idempotency-Key", idempotencyKey);
        return withinSla(r.post("/v1/payments"));
    }

    public Response payment(String token, String paymentId) {
        return withinSla(auth(token).get("/v1/payments/{id}", paymentId));
    }

    /** Raw access for negative tests (malformed bodies, unknown routes). */
    public RequestSpecification raw(String token) {
        return auth(token);
    }
}
