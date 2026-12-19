package com.neobank.tests.api;

import com.neobank.tests.core.ApiTestBase;
import com.neobank.tests.core.Payments;
import io.restassured.response.Response;
import org.testng.annotations.Test;

import java.math.BigDecimal;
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

/** Double-spend and money-conservation checks: the defects functional tests never find. */
public class ConcurrencyApiTest extends ApiTestBase {

    @Test(groups = {"regression", "concurrency"},
            description = "CONC-01 20 parallel payments of INR 10,000 from INR 1,00,000: exactly 10 succeed, no overdraft")
    public void parallelPaymentsCannotOverdraw() throws Exception {
        String meera = login(MEERA);
        ExecutorService pool = Executors.newFixedThreadPool(20);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Response>> futures = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            Callable<Response> call = () -> {
                go.await();
                return api.pay(meera, Payments.newKey(), Payments.of(MEERA_SAVINGS, ARJUN_SAVINGS, "10000.00").build());
            };
            futures.add(pool.submit(call));
        }
        go.countDown();
        int ok = 0;
        int rejected = 0;
        for (Future<Response> f : futures) {
            Response r = f.get();
            if (r.statusCode() == 201) ok++;
            else if (r.statusCode() == 422 && "INSUFFICIENT_FUNDS".equals(r.jsonPath().getString("code"))) rejected++;
        }
        pool.shutdown();

        assertThat(ok).as("successful payments").isEqualTo(10);
        assertThat(rejected).as("rejected for insufficient funds").isEqualTo(10);
        assertThat(balanceOf(meera, MEERA_SAVINGS)).as("final balance").isEqualByComparingTo("0.00");
    }

    @Test(groups = {"regression", "concurrency"},
            description = "CONC-02 Money is conserved: total of all balances is unchanged after mixed parallel payments")
    public void moneyIsConserved() throws Exception {
        String priya = login(PRIYA);
        String arjun = login(ARJUN);
        String meera = login(MEERA);
        BigDecimal before = total(priya, arjun, meera);

        ExecutorService pool = Executors.newFixedThreadPool(12);
        List<Callable<Response>> calls = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            calls.add(() -> api.pay(priya, Payments.newKey(), Payments.of(PRIYA_SAVINGS, MEERA_SAVINGS, "1234.56").build()));
            calls.add(() -> api.pay(arjun, Payments.newKey(), Payments.of(ARJUN_SAVINGS, PRIYA_CURRENT, "999.99").build()));
            calls.add(() -> api.pay(meera, Payments.newKey(), Payments.of(MEERA_SAVINGS, ARJUN_SAVINGS, "500.05").build()));
        }
        for (Future<Response> f : pool.invokeAll(calls)) assertThat(f.get().statusCode()).isEqualTo(201);
        pool.shutdown();

        assertThat(total(priya, arjun, meera)).isEqualByComparingTo(before);
    }

    private BigDecimal total(String priya, String arjun, String meera) {
        Map<String, String> owners = Map.of(PRIYA_SAVINGS, priya, PRIYA_CURRENT, priya, ARJUN_SAVINGS, arjun, MEERA_SAVINGS, meera);
        return owners.entrySet().stream().map(e -> balanceOf(e.getValue(), e.getKey())).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
