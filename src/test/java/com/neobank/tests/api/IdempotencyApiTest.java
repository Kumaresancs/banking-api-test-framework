package com.neobank.tests.api;

import com.neobank.tests.core.ApiTestBase;
import com.neobank.tests.core.Payments;
import io.restassured.response.Response;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.neobank.tests.core.TestUsers.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

/** A mobile app retries on timeouts. Retries must never debit a customer twice. */
public class IdempotencyApiTest extends ApiTestBase {

    @Test(groups = {"smoke", "resilience"}, description = "IDEM-01 Replaying a payment returns the original and debits once")
    public void replayReturnsOriginalAndDebitsOnce() {
        String priya = login(PRIYA);
        String key = Payments.newKey();
        Map<String, Object> body = Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "2500.00").build();

        String first = api.pay(priya, key, body).then().statusCode(201).extract().path("paymentId");
        api.pay(priya, key, body).then()
                .statusCode(201)
                .header("Idempotent-Replayed", "true")
                .body("paymentId", equalTo(first));

        assertThat(balanceOf(priya, PRIYA_SAVINGS)).isEqualByComparingTo("997500.00");
    }

    @Test(groups = {"regression", "resilience"}, description = "IDEM-02 Same key with a different body is rejected with 409")
    public void sameKeyDifferentBodyConflicts() {
        String priya = login(PRIYA);
        String key = Payments.newKey();
        api.pay(priya, key, Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "100.00").build()).then().statusCode(201);
        api.pay(priya, key, Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "900.00").build()).then()
                .statusCode(409)
                .body("code", equalTo("IDEMPOTENCY_CONFLICT"));
        assertThat(balanceOf(priya, PRIYA_SAVINGS)).isEqualByComparingTo("999900.00");
    }

    @Test(groups = {"regression", "resilience"}, description = "IDEM-03 A payment without an Idempotency-Key is refused")
    public void missingKeyIsRefused() {
        String priya = login(PRIYA);
        api.pay(priya, null, Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "100.00").build()).then()
                .statusCode(400)
                .body("code", equalTo("IDEMPOTENCY_KEY_REQUIRED"));
        assertThat(balanceOf(priya, PRIYA_SAVINGS)).isEqualByComparingTo("1000000.00");
    }

    @Test(groups = {"regression", "concurrency", "resilience"},
            description = "IDEM-04 Ten simultaneous retries of one payment still debit once")
    public void simultaneousRetriesDebitOnce() throws Exception {
        String priya = login(PRIYA);
        String key = Payments.newKey();
        Map<String, Object> body = Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "1000.00").build();

        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Response>> futures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Callable<Response> call = () -> {
                go.await();
                return api.pay(priya, key, body);
            };
            futures.add(pool.submit(call));
        }
        go.countDown();
        List<String> ids = new ArrayList<>();
        for (Future<Response> f : futures) {
            Response r = f.get();
            assertThat(r.statusCode()).isEqualTo(201);
            ids.add(r.jsonPath().getString("paymentId"));
        }
        pool.shutdown();

        assertThat(ids).as("all retries return the same payment").containsOnly(ids.get(0));
        assertThat(balanceOf(priya, PRIYA_SAVINGS)).isEqualByComparingTo("999000.00");
    }

    @Test(groups = {"regression", "security"}, description = "IDEM-05 Idempotency keys are scoped per customer")
    public void keysAreScopedPerCustomer() {
        String key = "shared-key-123";
        String a = api.pay(login(PRIYA), key, Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "10.00").build())
                .then().statusCode(201).extract().path("paymentId");
        String b = api.pay(login(MEERA), key, Payments.of(MEERA_SAVINGS, ARJUN_SAVINGS, "10.00").build())
                .then().statusCode(201).extract().path("paymentId");
        assertThat(a).isNotEqualTo(b);
    }
}
