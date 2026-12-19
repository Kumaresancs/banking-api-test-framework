package com.neobank.tests.core;

import com.neobank.api.Faults;
import com.neobank.api.NeoBankApiServer;
import io.restassured.response.Response;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;

import java.io.IOException;
import java.math.BigDecimal;

/**
 * Every test gets a freshly seeded in-process API, so tests are independent and can run in any order.
 * Set -Dbase.url=https://... to run the same suite against a deployed environment seeded with the same data.
 */
public abstract class ApiTestBase {

    protected ApiClient api;
    private NeoBankApiServer server;

    @BeforeMethod(alwaysRun = true)
    public void startApi() throws IOException {
        String baseUrl = System.getProperty("base.url", "");
        if (baseUrl.isBlank()) {
            server = NeoBankApiServer.start(0, Faults.fromSystemProperty());
            baseUrl = "http://127.0.0.1:" + server.port();
        }
        api = new ApiClient(baseUrl);
    }

    @AfterMethod(alwaysRun = true)
    public void stopApi() {
        if (server != null) server.stop();
        server = null;
    }

    protected String login(TestUsers user) {
        return api.login(user);
    }

    protected BigDecimal balanceOf(String token, String accountId) {
        Response r = api.balance(token, accountId);
        r.then().statusCode(200);
        return new BigDecimal(r.jsonPath().getString("availableBalance"));
    }
}
