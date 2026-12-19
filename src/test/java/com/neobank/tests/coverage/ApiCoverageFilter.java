package com.neobank.tests.coverage;

import io.restassured.filter.Filter;
import io.restassured.filter.FilterContext;
import io.restassured.response.Response;
import io.restassured.specification.FilterableRequestSpecification;
import io.restassured.specification.FilterableResponseSpecification;

import java.net.URI;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Records every (method, path, status) the suite exercises, for the API coverage report. */
public final class ApiCoverageFilter implements Filter {

    public static final ApiCoverageFilter INSTANCE = new ApiCoverageFilter();

    public record Call(String method, String path, int status) {}

    private final Set<Call> calls = ConcurrentHashMap.newKeySet();

    private ApiCoverageFilter() {}

    @Override
    public Response filter(FilterableRequestSpecification req, FilterableResponseSpecification res, FilterContext ctx) {
        Response response = ctx.next(req, res);
        calls.add(new Call(req.getMethod().toUpperCase(), URI.create(req.getURI()).getPath(), response.statusCode()));
        return response;
    }

    public Set<Call> calls() {
        return Set.copyOf(calls);
    }
}
