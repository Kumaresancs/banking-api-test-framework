package com.neobank.tests.api;

import com.neobank.tests.core.ApiTestBase;
import com.neobank.tests.core.Payments;
import io.restassured.response.Response;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import static com.neobank.tests.core.TestUsers.*;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;

public class AccountsApiTest extends ApiTestBase {

    @Test(groups = {"smoke", "contract"}, description = "ACC-01 A customer sees only their own accounts")
    public void listsOnlyOwnAccounts() {
        api.accounts(login(PRIYA)).then()
                .statusCode(200)
                .body(matchesJsonSchemaInClasspath("schemas/accounts.json"))
                .body("items.accountId", containsInAnyOrder(PRIYA_SAVINGS, PRIYA_CURRENT));
    }

    @Test(groups = {"contract", "security"}, description = "ACC-02 Account details show only a masked account number")
    public void accountDetailsAreMasked() {
        api.account(login(PRIYA), PRIYA_SAVINGS).then()
                .statusCode(200)
                .body(matchesJsonSchemaInClasspath("schemas/account.json"))
                .body("maskedNumber", equalTo("XXXXXXXX1001"));
    }

    @Test(groups = {"smoke", "contract"}, description = "ACC-03 Balance is returned as an exact decimal string")
    public void balanceIsExactDecimalString() {
        api.balance(login(PRIYA), PRIYA_SAVINGS).then()
                .statusCode(200)
                .body(matchesJsonSchemaInClasspath("schemas/balance.json"))
                .body("availableBalance", equalTo("1000000.00"))
                .header("Cache-Control", "no-store");
    }

    @DataProvider
    public Object[][] accountReads() {
        return new Object[][]{
                {"details", (BiFunction<String, String, Response>) (t, id) -> api.account(t, id)},
                {"balance", (BiFunction<String, String, Response>) (t, id) -> api.balance(t, id)},
                {"transactions", (BiFunction<String, String, Response>) (t, id) -> api.transactions(t, id, Map.of())},
        };
    }

    @Test(groups = {"security"}, dataProvider = "accountReads",
            description = "ACC-04 Another customer's account cannot be read (BOLA, OWASP API1)")
    public void otherCustomersAccountIsNotVisible(String what, BiFunction<String, String, Response> read) {
        read.apply(login(ARJUN), PRIYA_SAVINGS).then()
                .statusCode(404)
                .body("code", equalTo("ACCOUNT_NOT_FOUND"));
    }

    @Test(groups = {"security"}, description = "ACC-05 Unknown and foreign accounts look identical (no id enumeration)")
    public void unknownAndForeignAccountsAreIndistinguishable() {
        String arjun = login(ARJUN);
        Response foreign = api.account(arjun, PRIYA_SAVINGS);
        Response unknown = api.account(arjun, "ACC-9999");
        assertThat(foreign.statusCode()).isEqualTo(unknown.statusCode()).isEqualTo(404);
        assertThat(foreign.jsonPath().getString("detail")).isEqualTo(unknown.jsonPath().getString("detail"));
    }

    @Test(groups = {"regression", "contract"}, description = "TXN-01 Transactions are paginated with a running balance")
    public void transactionsArePaginatedWithRunningBalance() {
        String priya = login(PRIYA);
        for (String amount : List.of("100.00", "200.00", "300.00")) {
            api.pay(priya, Payments.newKey(), Payments.of(PRIYA_SAVINGS, ARJUN_SAVINGS, amount).build())
                    .then().statusCode(201);
        }
        api.transactions(priya, PRIYA_SAVINGS, Map.of("page", 0, "size", 2)).then()
                .statusCode(200)
                .body(matchesJsonSchemaInClasspath("schemas/transactions.json"))
                .body("total", equalTo(3))
                .body("items", hasSize(2))
                .body("items.type", everyItem(equalTo("DEBIT")))
                .body("items.balanceAfter", contains("999900.00", "999700.00"));
        api.transactions(priya, PRIYA_SAVINGS, Map.of("page", 1, "size", 2)).then()
                .statusCode(200)
                .body("items.balanceAfter", contains("999400.00"));
    }

    @DataProvider
    public Object[][] badPageSizes() {
        return new Object[][]{{"0"}, {"101"}, {"-1"}, {"ten"}};
    }

    @Test(groups = {"regression"}, dataProvider = "badPageSizes", description = "TXN-02 Page size outside 1..100 is rejected")
    public void invalidPageSizeIsRejected(String size) {
        api.transactions(login(PRIYA), PRIYA_SAVINGS, Map.of("size", size)).then()
                .statusCode(400)
                .body(matchesJsonSchemaInClasspath("schemas/problem.json"))
                .body("code", equalTo("VALIDATION_ERROR"));
    }
}
