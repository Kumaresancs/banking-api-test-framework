package com.neobank.tests.api;

import com.neobank.tests.core.ApiTestBase;
import com.neobank.tests.core.Payments;
import io.restassured.response.Response;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.Map;

import static com.neobank.tests.core.TestUsers.*;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

public class PaymentsApiTest extends ApiTestBase {

    @Test(groups = {"smoke", "contract"}, description = "PAY-01 A payment debits and credits the exact amount")
    public void paymentMovesExactAmount() {
        String priya = login(PRIYA);
        String arjun = login(ARJUN);

        Response r = api.pay(priya, Payments.newKey(), Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "1500.50").build());
        r.then().statusCode(201)
                .body(matchesJsonSchemaInClasspath("schemas/payment.json"))
                .body("amount", equalTo("1500.50"))
                .body("status", equalTo("COMPLETED"));

        assertThat(balanceOf(priya, PRIYA_SAVINGS)).isEqualByComparingTo("998499.50");
        assertThat(balanceOf(arjun, ARJUN_SAVINGS)).isEqualByComparingTo("51500.50");
        api.payment(priya, r.jsonPath().getString("paymentId")).then().statusCode(200)
                .body(matchesJsonSchemaInClasspath("schemas/payment.json"));
    }

    @Test(groups = {"regression"}, description = "PAY-02 Money stays exact across many small payments (no floating point drift)")
    public void moneyStaysExactAcrossSmallPayments() {
        String priya = login(PRIYA);
        for (int i = 0; i < 10; i++) {
            api.pay(priya, Payments.newKey(), Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "0.10").build())
                    .then().statusCode(201);
        }
        assertThat(balanceOf(priya, PRIYA_SAVINGS)).isEqualByComparingTo("999999.00");
    }

    @DataProvider
    public Object[][] invalidPayments() {
        return new Object[][]{
                // label, body, expected status, expected code
                {"zero amount", Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "0.00").build(), 400, "INVALID_AMOUNT"},
                {"negative amount", Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "-100.00").build(), 400, "INVALID_AMOUNT"},
                {"3 decimal places", Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "10.001").build(), 400, "INVALID_AMOUNT"},
                {"not a number", Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "ten").build(), 400, "INVALID_AMOUNT"},
                {"JSON number, not string", Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, 100.5).build(), 400, "INVALID_AMOUNT"},
                {"missing toAccount", Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "10.00").without("toAccount").build(), 400, "VALIDATION_ERROR"},
                {"USD currency", Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "10.00").with("currency", "USD").build(), 422, "UNSUPPORTED_CURRENCY"},
                {"same account", Payments.of(PRIYA_SAVINGS, PRIYA_SAVINGS, "10.00").build(), 422, "SAME_ACCOUNT"},
                {"unknown beneficiary", Payments.of(PRIYA_SAVINGS, "ACC-9999", "10.00").build(), 422, "BENEFICIARY_NOT_FOUND"},
                {"reference over 35 chars", Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "10.00").with("reference", "x".repeat(36)).build(), 422, "INVALID_REFERENCE"},
                {"paying from someone else's account", Payments.of(ARJUN_SAVINGS, PRIYA_CURRENT, "10.00").build(), 404, "ACCOUNT_NOT_FOUND"},
        };
    }

    @Test(groups = {"regression", "negative"}, dataProvider = "invalidPayments",
            description = "PAY-03 Invalid payments are rejected with a precise error and no money moves")
    public void invalidPaymentIsRejectedAndNoMoneyMoves(String label, Map<String, Object> body, int status, String code) {
        String priya = login(PRIYA);
        api.pay(priya, Payments.newKey(), body).then()
                .statusCode(status)
                .contentType("application/problem+json")
                .body(matchesJsonSchemaInClasspath("schemas/problem.json"))
                .body("code", equalTo(code));
        assertThat(balanceOf(priya, PRIYA_SAVINGS)).as("balance after: " + label).isEqualByComparingTo("1000000.00");
    }

    @DataProvider
    public Object[][] perPaymentLimit() {
        return new Object[][]{
                {"199999.99", 201, null},
                {"200000.00", 201, null},
                {"200000.01", 422, "PER_TRANSACTION_LIMIT_EXCEEDED"},
        };
    }

    @Test(groups = {"regression", "boundary"}, dataProvider = "perPaymentLimit",
            description = "PAY-04 Per-payment limit of INR 200000.00 holds at, below and just above the boundary")
    public void perPaymentLimitBoundary(String amount, int status, String code) {
        Response r = api.pay(login(PRIYA), Payments.newKey(), Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, amount).build());
        r.then().statusCode(status);
        if (code != null) r.then().body("code", equalTo(code));
    }

    @Test(groups = {"regression", "boundary"}, description = "PAY-05 Daily limit of INR 500000.00 is enforced across payments")
    public void dailyLimitIsEnforced() {
        String priya = login(PRIYA);
        for (String amount : new String[]{"200000.00", "200000.00", "100000.00"}) {
            api.pay(priya, Payments.newKey(), Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, amount).build())
                    .then().statusCode(201);
        }
        api.pay(priya, Payments.newKey(), Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "0.01").build()).then()
                .statusCode(422)
                .body("code", equalTo("DAILY_LIMIT_EXCEEDED"));
        assertThat(balanceOf(priya, PRIYA_SAVINGS)).isEqualByComparingTo("500000.00");
    }

    @Test(groups = {"regression", "boundary"}, description = "PAY-06 A payment can use the full balance but not one paisa more")
    public void insufficientFundsBoundary() {
        String priya = login(PRIYA);
        api.pay(priya, Payments.newKey(), Payments.of(PRIYA_CURRENT, ARJUN_SAVINGS, "20000.01").build()).then()
                .statusCode(422)
                .body("code", equalTo("INSUFFICIENT_FUNDS"));
        api.pay(priya, Payments.newKey(), Payments.of(PRIYA_CURRENT, ARJUN_SAVINGS, "20000.00").build()).then()
                .statusCode(201);
        assertThat(balanceOf(priya, PRIYA_CURRENT)).isEqualByComparingTo("0.00");
    }

    @Test(groups = {"security"}, description = "PAY-07 A payment can only be read by the customer who made it (BOLA)")
    public void paymentIsVisibleOnlyToOwner() {
        String paymentId = api.pay(login(PRIYA), Payments.newKey(), Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, "10.00").build())
                .then().statusCode(201).extract().path("paymentId");
        api.payment(login(MEERA), paymentId).then()
                .statusCode(404)
                .body("code", equalTo("PAYMENT_NOT_FOUND"));
    }
}
