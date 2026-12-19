package com.neobank.tests.coverage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.testng.ISuite;
import org.testng.ISuiteListener;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Compares what the suite exercised with what the OpenAPI contract documents:
 * every operation x every documented response code. Writes target/api-coverage.md.
 * Uncovered rows are the backlog (and the input to the Copilot "coverage-gaps" prompt).
 */
public class ApiCoverageReporter implements ISuiteListener {

    static final Path SPEC = Path.of("openapi/neobank-payments.yaml");
    static final Path REPORT = Path.of("target/api-coverage.md");

    public record Row(String method, String path, String status, boolean covered) {}

    @Override
    public void onFinish(ISuite suite) {
        try {
            List<Row> rows = compare(SPEC, ApiCoverageFilter.INSTANCE.calls());
            Files.createDirectories(REPORT.getParent());
            Files.writeString(REPORT, markdown(rows));
            long covered = rows.stream().filter(Row::covered).count();
            System.out.printf("%nAPI coverage: %d/%d documented responses exercised (%.0f%%). Report: %s%n",
                    covered, rows.size(), 100.0 * covered / rows.size(), REPORT);
        } catch (IOException e) {
            throw new IllegalStateException("Could not write API coverage report", e);
        }
    }

    public static List<Row> compare(Path spec, Set<ApiCoverageFilter.Call> calls) throws IOException {
        JsonNode paths = new ObjectMapper(new YAMLFactory()).readTree(spec.toFile()).path("paths");
        List<Row> rows = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> it = paths.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> p = it.next();
            Pattern template = Pattern.compile("^" + p.getKey().replaceAll("\\{[^/]+}", "[^/]+") + "$");
            Iterator<Map.Entry<String, JsonNode>> ops = p.getValue().fields();
            while (ops.hasNext()) {
                Map.Entry<String, JsonNode> op = ops.next();
                String method = op.getKey().toUpperCase();
                Iterator<String> codes = op.getValue().path("responses").fieldNames();
                while (codes.hasNext()) {
                    String code = codes.next();
                    boolean covered = calls.stream().anyMatch(c -> c.method().equals(method)
                            && template.matcher(c.path()).matches()
                            && String.valueOf(c.status()).equals(code));
                    rows.add(new Row(method, p.getKey(), code, covered));
                }
            }
        }
        return rows;
    }

    static String markdown(List<Row> rows) {
        long covered = rows.stream().filter(Row::covered).count();
        StringBuilder sb = new StringBuilder("# API coverage\n\n")
                .append(String.format("Documented responses exercised: **%d/%d (%.0f%%)**%n%n", covered, rows.size(),
                        100.0 * covered / rows.size()))
                .append("| Method | Path | Status | Covered |\n|---|---|---|---|\n");
        rows.forEach(r -> sb.append(String.format("| %s | `%s` | %s | %s |%n", r.method(), r.path(), r.status(),
                r.covered() ? "yes" : "**no**")));
        return sb.toString();
    }
}
