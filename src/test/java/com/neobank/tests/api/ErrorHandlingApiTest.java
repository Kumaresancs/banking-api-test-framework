package com.neobank.tests.api;

import com.neobank.tests.core.ApiTestBase;
import io.restassured.response.Response;
import org.testng.annotations.Test;

import static com.neobank.tests.core.TestUsers.PRIYA;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

public class ErrorHandlingApiTest extends ApiTestBase {

    @Test(groups = {"security", "contract"}, description = "ERR-01 Malformed JSON gets a clean 400 with no internal details leaked")
    public void malformedJsonDoesNotLeakInternals() {
        Response r = api.raw(login(PRIYA))
                .header("Idempotency-Key", "k-malformed")
                .body("{\"fromAccount\": \"ACC-1001\", \"amount\": ")
                .post("/v1/payments");
        r.then().statusCode(400)
                .contentType("application/problem+json")
                .body(matchesJsonSchemaInClasspath("schemas/problem.json"))
                .body("code", equalTo("MALFORMED_JSON"));
        assertThat(r.asString()).as("no stack trace or library names (OWASP API8)")
                .doesNotContainIgnoringCase("exception")
                .doesNotContainIgnoringCase("jackson")
                .doesNotContain("at com.");
    }

    @Test(groups = {"contract"}, description = "ERR-02 Unknown endpoints return a problem response, not an HTML page")
    public void unknownEndpointReturnsProblem() {
        api.raw(login(PRIYA)).get("/v1/admin/users").then()
                .statusCode(404)
                .contentType("application/problem+json")
                .body(matchesJsonSchemaInClasspath("schemas/problem.json"));
    }

    @Test(groups = {"contract"}, description = "ERR-03 Every error carries a trace id that matches the X-Trace-Id header")
    public void errorTraceIdMatchesHeader() {
        Response r = api.account(login(PRIYA), "ACC-9999");
        r.then().statusCode(404);
        assertThat(r.jsonPath().getString("traceId")).isNotBlank().isEqualTo(r.header("X-Trace-Id"));
    }
}
