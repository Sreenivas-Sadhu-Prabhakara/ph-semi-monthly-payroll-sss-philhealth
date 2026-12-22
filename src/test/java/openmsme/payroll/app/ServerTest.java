package openmsme.payroll.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import openmsme.payroll.domain.Rates;

class ServerTest {

    @TempDir
    Path dir;

    private Server server;
    private String base;
    private final HttpClient client = HttpClient.newHttpClient();

    /** The bundled starter with every section marked checked, so posting is possible in a test. */
    private Rates verifiedStarter() throws IOException {
        Path file = dir.resolve("rates.json");
        RateFile.writeStarter(file);
        Files.writeString(file, Files.readString(file, StandardCharsets.UTF_8)
                .replace("\"verified\": false", "\"verified\": true"));
        return RateFile.load(file);
    }

    private void startWith(Rates rates) throws IOException {
        Clock clock = Clock.fixed(Instant.parse("2026-04-01T06:00:00Z"), ZoneOffset.UTC);
        server = new Server(Store.open(dir.resolve("data.json")), rates,
                dir.resolve("rates.json").toString(), clock,
                new InetSocketAddress("127.0.0.1", 0));
        server.start();
        base = "http://127.0.0.1:" + server.address().getPort();
    }

    @BeforeEach
    void start() throws IOException {
        startWith(verifiedStarter());
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop();
        }
    }

    private HttpResponse<String> call(String method, String path, String body) throws Exception {
        HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(base + path));
        r.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        return client.send(r.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void servesTheInterface() throws Exception {
        HttpResponse<String> r = call("GET", "/", null);
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("<title>PH Semi-Monthly Payroll"));
        assertEquals(200, call("GET", "/assets/app.js", null).statusCode());
        assertEquals(404, call("GET", "/../pom.xml", null).statusCode());
        assertEquals(404, call("GET", "/nothing.html", null).statusCode());
        assertEquals(405, call("PUT", "/assets/app.js", "{}").statusCode());
    }

    @Test
    void runsAWholeSemiMonthlyPayrollEndToEnd() throws Exception {
        assertEquals(200, call("PUT", "/api/employer",
                "{\"name\":\"Sampaguita Bakeshop\",\"tin\":\"123-456-789-000\"}").statusCode());

        HttpResponse<String> added = call("POST", "/api/employee",
                "{\"name\":\"Maria Santos\",\"employeeNumber\":\"EMP-1\",\"monthlyBasicSalary\":\"50,000.00\","
                        + "\"sssNumber\":\"34-1234567-8\",\"tin\":\"123-456-789-001\"}");
        assertEquals(200, added.statusCode(), added.body());
        assertEquals("E1", Json.parseObject(added.body()).get("id"));

        // Put everybody active on the cut-off in one go.
        HttpResponse<String> everyone = call("POST", "/api/payroll/everyone?period=2026-03-H2", "{}");
        assertEquals(200, everyone.statusCode(), everyone.body());
        Map<String, Object> payroll = Json.parseObject(everyone.body());
        assertEquals(1, ((List<?>) payroll.get("payslips")).size());

        // Overtime, a non-taxable allowance and a salary loan.
        HttpResponse<String> entry = call("PUT", "/api/entry?period=2026-03-H2&employee=E1",
                "{\"absentDays\":\"0.5\",\"earnings\":[{\"label\":\"Overtime\",\"amount\":\"1,500.00\","
                        + "\"taxable\":true},{\"label\":\"Rice allowance\",\"amount\":\"2000\"}],"
                        + "\"deductions\":[{\"label\":\"SSS salary loan\",\"amount\":\"1200\"}]}");
        assertEquals(200, entry.statusCode(), entry.body());
        Map<String, Object> slip = Codec.asMap(((List<?>) Json.parseObject(entry.body()).get("payslips")).get(0));
        assertEquals("25,000.00", slip.get("basicPay"));
        assertFalse((Boolean) slip.get("draft"), "the tables were marked checked for this test");
        assertFalse((Boolean) slip.get("overDeducted"));

        assertEquals(200, call("PUT", "/api/payroll?period=2026-03-H2",
                "{\"payDate\":\"2026-03-31\"}").statusCode());

        HttpResponse<String> posted = call("POST", "/api/payroll/post?period=2026-03-H2", "{}");
        assertEquals(200, posted.statusCode(), posted.body());
        assertEquals(Boolean.TRUE, Json.parseObject(posted.body()).get("posted"));
        assertEquals("2026-04-01", Json.parseObject(posted.body()).get("postedOn"));

        // A posted run is frozen until it is reopened.
        assertEquals(409, call("PUT", "/api/entry?period=2026-03-H2&employee=E1", "{}").statusCode());
        assertEquals(200, call("POST", "/api/payroll/reopen?period=2026-03-H2", "{}").statusCode());
        assertEquals(200, call("PUT", "/api/entry?period=2026-03-H2&employee=E1", "{}").statusCode());

        HttpResponse<String> payslip = call("GET", "/api/payslip.html?period=2026-03-H2&employee=E1", null);
        assertEquals(200, payslip.statusCode());
        assertTrue(payslip.body().contains("Maria Santos"));
        assertTrue(payslip.body().contains("Verify against the current circular"));

        HttpResponse<String> csv = call("GET", "/api/register.csv?period=2026-03-H2", null);
        assertEquals(200, csv.statusCode());
        assertTrue(csv.headers().firstValue("Content-Disposition").orElse("")
                .contains("payroll-register-2026-03-H2.csv"));
        assertTrue(csv.body().contains("Maria Santos"));

        HttpResponse<String> rem = call("GET", "/api/remittance?month=2026-03", null);
        assertEquals(200, rem.statusCode(), rem.body());
        assertTrue(rem.body().contains("Contribution collection list (R-3) and Payment Reference Number"));
        assertTrue(call("GET", "/api/remittance.html?month=2026-03", null).body().contains("Form 1601-C"));
        assertTrue(call("GET", "/api/remittance.csv?month=2026-03", null).body().contains("tax_withheld"));

        Map<String, Object> state = Json.parseObject(call("GET", "/api/state", null).body());
        assertEquals("2026-04-01", state.get("today"));
        assertEquals(1, ((List<?>) state.get("runs")).size());
        assertEquals(Boolean.TRUE, Codec.asMap(state.get("rates")).get("verified"));
    }

    @Test
    void refusesToPostWhileTheRateTablesAreUnverified() throws Exception {
        server.stop();
        startWith(RateFile.starter());

        assertEquals(200, call("POST", "/api/employee",
                "{\"name\":\"Jun Reyes\",\"monthlyBasicSalary\":\"20000\"}").statusCode());
        assertEquals(200, call("POST", "/api/payroll/everyone?period=2026-03-H2", "{}").statusCode());
        assertEquals(200, call("PUT", "/api/payroll?period=2026-03-H2",
                "{\"payDate\":\"2026-03-31\"}").statusCode());

        HttpResponse<String> post = call("POST", "/api/payroll/post?period=2026-03-H2", "{}");
        assertEquals(409, post.statusCode(), post.body());
        assertTrue(post.body().contains("not verified"), post.body());

        // Drafts are still produced, so the employer can see what the figures would be.
        HttpResponse<String> payslip = call("GET", "/api/payslip.html?period=2026-03-H2&employee=E1", null);
        assertTrue(payslip.body().contains("DRAFT"));
        // The interface is told exactly which tables are still unchecked, so it can say so.
        Map<String, Object> rates = Codec.asMap(Json.parseObject(call("GET", "/api/state", null).body())
                .get("rates"));
        assertEquals(Boolean.FALSE, rates.get("verified"));
        assertEquals(List.of("SSS", "PhilHealth", "Pag-IBIG", "BIR withholding"), rates.get("unverified"));
    }

    private String tax(String period) throws Exception {
        Map<String, Object> run = Json.parseObject(call("GET", "/api/payroll?period=" + period, null).body());
        return (String) Codec.asMap(((List<?>) run.get("payslips")).get(0)).get("withholdingTax");
    }

    @Test
    void offersThePrintedTaxTableAndLeavesPostedCutOffsAsTheyWere() throws Exception {
        server.stop();
        Path file = dir.resolve("rates.json");
        Files.writeString(file, RateFileTest.oldStarter().replace("\"verified\": false", "\"verified\": true"));
        startWith(RateFile.load(file));

        assertEquals(200, call("POST", "/api/employee",
                "{\"name\":\"Maria Santos\",\"monthlyBasicSalary\":\"100000\"}").statusCode());
        for (String p : List.of("2026-12-H1", "2026-12-H2")) {
            assertEquals(200, call("POST", "/api/payroll/everyone?period=" + p, "{}").statusCode());
            assertEquals(200, call("PUT", "/api/payroll?period=" + p, "{\"payDate\":\"2026-12-31\"}").statusCode());
        }
        assertEquals(200, call("POST", "/api/payroll/post?period=2026-12-H1", "{}").statusCode());

        // The saved table stays in use until the employer takes the other one, and the page can say so.
        Map<String, Object> w = Codec.asMap(Codec.asMap(Json.parseObject(call("GET", "/api/state", null).body())
                .get("rates")).get("withholding"));
        assertTrue(w.containsKey("printedTable"));
        assertEquals("8,437.50", tax("2026-12-H1"));
        String slip = call("GET", "/api/payslip.html?period=2026-12-H1&employee=E1", null).body();
        String csv = call("GET", "/api/register.csv?period=2026-12-H1", null).body();
        String draft = tax("2026-12-H2");

        HttpResponse<String> taken = call("POST", "/api/rates/printed-tax-table", "{}");
        assertEquals(200, taken.statusCode(), taken.body());
        assertFalse(taken.body().contains("printedTable"));
        assertFalse(RateFile.hasDerivedTable(RateFile.load(file)));
        assertFalse(tax("2026-12-H2").equals(draft), "a draft uses the table now on file");
        assertEquals("8,437.50", tax("2026-12-H1"));
        assertEquals(409, call("POST", "/api/rates/printed-tax-table", "{}").statusCode());

        // Still so after a restart.
        server.stop();
        startWith(RateFile.load(file));
        assertEquals("8,437.50", tax("2026-12-H1"));
        assertEquals(slip, call("GET", "/api/payslip.html?period=2026-12-H1&employee=E1", null).body());
        assertEquals(csv, call("GET", "/api/register.csv?period=2026-12-H1", null).body());
        assertTrue(call("GET", "/api/payroll?period=2026-12-H1", null).body().contains("keeps the figures it was posted with"));

        String reopened = call("POST", "/api/payroll/reopen?period=2026-12-H1", "{}").body();
        assertFalse(reopened.contains("keeps the figures it was posted with"));
        assertEquals("8,437.45", tax("2026-12-H1"));
    }

    /** What a version before 22 December 2026 saved: a posted cut-off without its salaries and rates. */
    @Test
    void freezesCutOffsAnEarlierVersionPosted() throws Exception {
        assertEquals(200, call("POST", "/api/employee",
                "{\"name\":\"Maria Santos\",\"monthlyBasicSalary\":\"50000\"}").statusCode());
        String p = "2026-11-H2";
        call("POST", "/api/payroll/everyone?period=" + p, "{}");
        call("PUT", "/api/payroll?period=" + p, "{\"payDate\":\"2026-11-30\"}");
        assertEquals(200, call("POST", "/api/payroll/post?period=" + p, "{}").statusCode());
        server.stop();
        Path data = dir.resolve("data.json");
        Map<String, Object> saved = Json.parseObject(Files.readString(data));
        Map<String, Object> run = Codec.asMap(((List<?>) saved.get("runs")).get(0));
        run.remove("postedPay");
        run.remove("postedRates");
        Files.writeString(data, Json.pretty(saved));

        startWith(RateFile.load(dir.resolve("rates.json")));
        String slip = call("GET", "/api/payslip.html?period=" + p + "&employee=E1", null).body();
        String month = call("GET", "/api/remittance.csv?month=2026-11", null).body();
        assertTrue(slip.contains("50,000.00"));

        // A raise, then next year's rate typed into the file and a restart.
        assertEquals(200, call("PUT", "/api/employee?id=E1",
                "{\"name\":\"Maria Santos\",\"monthlyBasicSalary\":\"20000\"}").statusCode());
        server.stop();
        Path file = dir.resolve("rates.json");
        Files.writeString(file, Files.readString(file)
                .replace("\"premiumRatePercent\": \"5.0\"", "\"premiumRatePercent\": \"6.0\""));
        startWith(RateFile.load(file));
        assertEquals(slip, call("GET", "/api/payslip.html?period=" + p + "&employee=E1", null).body());
        assertEquals(month, call("GET", "/api/remittance.csv?month=2026-11", null).body());
        assertTrue(call("GET", "/api/payroll?period=" + p, null).body().contains("differently for: Maria Santos."));
    }

    @Test
    void warnsWhenPayIsOlderThanTheTaxTable() throws Exception {
        call("POST", "/api/employee", "{\"name\":\"Maria Santos\",\"monthlyBasicSalary\":\"50000\"}");
        String p = "/api/payroll?period=2022-12-H2";
        call("POST", "/api/payroll/everyone?period=2022-12-H2", "{}");
        assertTrue(call("PUT", p, "{\"payDate\":\"2022-12-31\"}").body().contains("this cut-off is earlier"));
        // The table goes by the day the pay is given, not the days worked.
        assertFalse(call("PUT", p, "{\"payDate\":\"2023-01-01\"}").body().contains("this cut-off is earlier"));
    }

    @Test
    void reportsRuleViolationsAsClientErrors() throws Exception {
        assertEquals(400, call("POST", "/api/employee", "{\"name\":\"\"}").statusCode());
        assertEquals(400, call("POST", "/api/employee",
                "{\"name\":\"X\",\"monthlyBasicSalary\":\"twenty\"}").statusCode());
        assertEquals(400, call("GET", "/api/payroll?period=2026-13-H2", null).statusCode());
        assertEquals(400, call("GET", "/api/payroll", null).statusCode());
        assertEquals(400, call("GET", "/api/remittance?month=March", null).statusCode());
        assertEquals(400, call("PUT", "/api/employee?id=E9", "{\"name\":\"X\"}").statusCode());
        assertEquals(400, call("PUT", "/api/entry?period=2026-03-H2&employee=E9", "{}").statusCode());
        assertEquals(400, call("POST", "/api/employee", "{not json").statusCode());
        assertEquals(404, call("GET", "/api/nothing", null).statusCode());

        HttpResponse<String> badDays = call("POST", "/api/employee", "{\"name\":\"X\"}");
        assertEquals(200, badDays.statusCode());
        assertEquals(400, call("PUT", "/api/entry?period=2026-03-H2&employee=E1",
                "{\"absentDays\":\"99\"}").statusCode());
    }

    @Test
    void showsWhatTheTablesWouldComputeWithoutAnEmployeeOnFile() throws Exception {
        HttpResponse<String> r = call("GET", "/api/preview?monthly=30,000.00", null);
        assertEquals(200, r.statusCode(), r.body());
        Map<String, Object> m = Json.parseObject(r.body());
        assertEquals("30,000.00", m.get("monthlyCompensation"));
        assertTrue(m.get("verifyNotice").toString().contains("Verify against the current circular"));
        assertTrue(Codec.asMap(m.get("contributions")).get("employeeTotal") instanceof String);
    }

    @Test
    void refusesCrossOriginWrites() throws Exception {
        HttpRequest r = HttpRequest.newBuilder(URI.create(base + "/api/employee"))
                .header("Origin", "https://evil.example")
                .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"x\"}")).build();
        assertEquals(403, client.send(r, HttpResponse.BodyHandlers.ofString()).statusCode());
    }
}
