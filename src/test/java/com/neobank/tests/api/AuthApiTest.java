package com.neobank.tests.api;

import com.neobank.tests.core.ApiTestBase;
import io.restassured.response.Response;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.Map;
import java.util.function.Function;

import static com.neobank.tests.core.TestUsers.PRIYA_SAVINGS;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

public class AuthApiTest extends ApiTestBase {

    @Test(groups = {"smoke", "contract"}, description = "AUTH-01 Valid credentials return a bearer token")
    public void validCredentialsReturnBearerToken() {
        api.token("priya", "Passw0rd!").then()
                .statusCode(200)
                .body(matchesJsonSchemaInClasspath("schemas/token.json"))
                .body("token_type", equalTo("Bearer"));
    }

    @Test(groups = {"security"}, description = "AUTH-02 Wrong password and unknown user get the same 401 (no user enumeration)")
    public void wrongPasswordAndUnknownUserAreIndistinguishable() {
        Response wrongPassword = api.token("priya", "WrongPass1");
        Response unknownUser = api.token("nobody", "Passw0rd!");
        for (Response r : new Response[]{wrongPassword, unknownUser}) {
            r.then().statusCode(401)
                    .contentType("application/problem+json")
                    .body(matchesJsonSchemaInClasspath("schemas/problem.json"))
                    .body("code", equalTo("INVALID_CREDENTIALS"));
        }
        assertThat(unknownUser.jsonPath().getString("detail")).isEqualTo(wrongPassword.jsonPath().getString("detail"));
    }

    @DataProvider
    public Object[][] protectedEndpoints() {
        return new Object[][]{
                {"GET /v1/accounts", (Function<String, Response>) t -> api.accounts(t)},
                {"GET /v1/accounts/{id}", (Function<String, Response>) t -> api.account(t, PRIYA_SAVINGS)},
                {"GET /v1/accounts/{id}/balance", (Function<String, Response>) t -> api.balance(t, PRIYA_SAVINGS)},
                {"GET /v1/accounts/{id}/transactions", (Function<String, Response>) t -> api.transactions(t, PRIYA_SAVINGS, Map.of())},
                {"POST /v1/payments", (Function<String, Response>) t -> api.pay(t, "k-1", Map.of("amount", "1.00"))},
                {"GET /v1/payments/{id}", (Function<String, Response>) t -> api.payment(t, "PAY-00000000")},
        };
    }

    @Test(groups = {"security"}, dataProvider = "protectedEndpoints",
            description = "AUTH-03 Every protected endpoint rejects a missing token (OWASP API2)")
    public void missingTokenIsRejected(String endpoint, Function<String, Response> call) {
        call.apply(null).then().statusCode(401).body("code", equalTo("UNAUTHENTICATED"));
    }

    @Test(groups = {"security"}, dataProvider = "protectedEndpoints",
            description = "AUTH-04 Every protected endpoint rejects a forged token")
    public void forgedTokenIsRejected(String endpoint, Function<String, Response> call) {
        String forged = login(com.neobank.tests.core.TestUsers.PRIYA) + "x";
        call.apply(forged).then().statusCode(401).body("code", equalTo("UNAUTHENTICATED"));
    }
}
