package openmsme.payroll.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import openmsme.payroll.domain.Book;
import openmsme.payroll.domain.Contributions;
import openmsme.payroll.domain.Employee;
import openmsme.payroll.domain.Entry;
import openmsme.payroll.domain.Money;
import openmsme.payroll.domain.Period;
import openmsme.payroll.domain.Rates;
import openmsme.payroll.domain.Register;
import openmsme.payroll.domain.Reports;
import openmsme.payroll.domain.Run;

/**
 * The local web interface and its JSON API, on the JDK's built-in HTTP server.
 * Same-origin only: the interface is served from the jar's resources and talks
 * to /api on the same loopback address. No outbound request of any kind.
 */
final class Server {

    private static final int MAX_BODY = 1 << 20;

    private final Store store;
    private volatile Rates rates;
    private final Clock clock;
    private final HttpServer http;
    private final String ratesPath;

    Server(Store store, Rates rates, String ratesPath, Clock clock, InetSocketAddress addr) throws IOException {
        this.store = store;
        this.rates = rates;
        this.ratesPath = ratesPath;
        this.clock = clock;
        // Earlier versions kept no salaries or rates with a posted cut-off: keep the figures it shows today.
        if (rates.verified() && store.read(Book::hasUnfrozenPosted)) {
            store.update(book -> book.freezePosted(rates));
        }
        this.http = HttpServer.create(addr, 0);
        http.createContext("/api/", this::api);
        http.createContext("/", this::asset);
    }

    void start() {
        http.start();
    }

    void stop() {
        http.stop(0);
    }

    InetSocketAddress address() {
        return http.getAddress();
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    // ---------- static files ----------

    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8", "css", "text/css; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "svg", "image/svg+xml");

    private void asset(HttpExchange ex) throws IOException {
        try (ex) {
            if (!"GET".equals(ex.getRequestMethod()) && !"HEAD".equals(ex.getRequestMethod())) {
                send(ex, 405, "text/plain; charset=utf-8", "method not allowed");
                return;
            }
            String p = ex.getRequestURI().getPath();
            if (p.equals("/")) {
                p = "/index.html";
            }
            // Only plain names under web/ are served; nothing with .. or a backslash.
            if (p.contains("..") || p.contains("\\") || !p.matches("/[A-Za-z0-9_./-]+")) {
                send(ex, 404, "text/plain; charset=utf-8", "not found");
                return;
            }
            String ext = p.substring(p.lastIndexOf('.') + 1);
            String type = TYPES.get(ext);
            try (InputStream in = Server.class.getResourceAsStream("/web" + p)) {
                if (in == null || type == null) {
                    send(ex, 404, "text/plain; charset=utf-8", "not found");
                    return;
                }
                send(ex, 200, type, in.readAllBytes());
            }
        }
    }

    // ---------- API ----------

    private void api(HttpExchange ex) throws IOException {
        try (ex) {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            Map<String, String> q = query(ex.getRequestURI().getRawQuery());
            try {
                if (!"GET".equals(method) && !sameOrigin(ex)) {
                    sendError(ex, 403, "cross-origin request refused");
                    return;
                }
                route(ex, method, path, q);
            } catch (IllegalArgumentException e) {
                sendError(ex, 400, e.getMessage());
            } catch (IllegalStateException e) {
                sendError(ex, 409, e.getMessage());
            }
        }
    }

    private void route(HttpExchange ex, String method, String path, Map<String, String> q) throws IOException {
        switch (method + " " + path) {
            case "GET /api/state" -> sendJson(ex, 200, state());
            case "PUT /api/employer" -> {
                Map<String, Object> b = body(ex);
                store.update(book -> book.setEmployer(Codec.employer(b)));
                sendJson(ex, 200, Codec.employer(store.read(Book::employer)));
            }
            case "POST /api/employee" -> {
                Map<String, Object> b = body(ex);
                Employee saved = store.write(book -> book.add(Codec.employeeFromRequest(b, "")));
                sendJson(ex, 200, Codec.employee(saved));
            }
            case "PUT /api/employee" -> {
                Map<String, Object> b = body(ex);
                String id = require(q, "id");
                store.update(book -> book.update(id, Codec.employeeFromRequest(b, id)));
                Employee saved = store.read((Book book) -> book.employee(id));
                sendJson(ex, 200, Codec.employee(saved));
            }
            case "DELETE /api/employee" -> {
                String id = require(q, "id");
                store.update(book -> book.remove(id));
                sendJson(ex, 200, Map.of("deleted", id));
            }
            case "GET /api/payroll" -> sendJson(ex, 200, payroll(period(q)));
            case "PUT /api/payroll" -> {
                Map<String, Object> b = body(ex);
                Period p = period(q);
                LocalDate date = Codec.date(b, "payDate");
                store.update(book -> book.run(p).setPayDate(date));
                sendJson(ex, 200, payroll(p));
            }
            case "PUT /api/entry" -> {
                Map<String, Object> b = body(ex);
                Period p = period(q);
                String id = require(q, "employee");
                store.update(book -> {
                    book.employee(id);
                    book.run(p).put(Codec.entryFromRequest(b, id));
                });
                sendJson(ex, 200, payroll(p));
            }
            case "DELETE /api/entry" -> {
                Period p = period(q);
                String id = require(q, "employee");
                store.update(book -> book.run(p).remove(id));
                sendJson(ex, 200, payroll(p));
            }
            case "POST /api/payroll/everyone" -> {
                Period p = period(q);
                store.update(book -> {
                    Run run = book.run(p);
                    for (Employee e : book.activeEmployees()) {
                        if (run.entry(e.id()) == null) {
                            run.put(Entry.empty(e.id()));
                        }
                    }
                });
                sendJson(ex, 200, payroll(p));
            }
            case "POST /api/payroll/post" -> {
                Period p = period(q);
                store.update(book -> book.post(p, rates, today()));
                sendJson(ex, 200, payroll(p));
            }
            case "POST /api/payroll/reopen" -> {
                Period p = period(q);
                store.update(book -> {
                    Run run = book.existingRun(p);
                    if (run == null) {
                        throw new IllegalArgumentException("there is no payroll " + p.key());
                    }
                    run.reopen();
                });
                sendJson(ex, 200, payroll(p));
            }
            case "GET /api/payslip.html" -> {
                Period p = period(q);
                String id = require(q, "employee");
                String html = store.read(book -> Reports.payslipHtml(book.payslip(p, id, rates),
                        book.employer(), book.ratesFor(p, rates)));
                send(ex, 200, "text/html; charset=utf-8", html);
            }
            case "GET /api/register.csv" -> {
                Period p = period(q);
                String csv = store.read(book -> Reports.registerCsv(book.register(p, rates)));
                attachment(ex, "payroll-register-" + p.key() + ".csv");
                send(ex, 200, "text/csv; charset=utf-8", csv);
            }
            case "GET /api/remittance" -> sendJson(ex, 200,
                    store.read(book -> Codec.remittanceView(book.remittance(month(q), rates))));
            case "GET /api/remittance.html" -> {
                YearMonth m = month(q);
                String html = store.read(book -> Reports.remittanceHtml(book.remittance(m, rates),
                        book.employer(), rates));
                send(ex, 200, "text/html; charset=utf-8", html);
            }
            case "GET /api/remittance.csv" -> {
                YearMonth m = month(q);
                String csv = store.read(book -> Reports.remittanceCsv(book.remittance(m, rates)));
                attachment(ex, "remittance-" + m + ".csv");
                send(ex, 200, "text/csv; charset=utf-8", csv);
            }
            case "POST /api/rates/printed-tax-table" -> {
                usePrintedTaxTable();
                sendJson(ex, 200, state());
            }
            // Shows what the shipped tables would compute for one monthly salary, with no employee on file.
            case "GET /api/preview" -> {
                long monthly = Money.parse(q.getOrDefault("monthly", "0"));
                Contributions c = Contributions.of(rates, monthly);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("monthlyCompensation", Money.format(monthly));
                m.put("monthlySalaryCredit", Money.format(c.sssMonthlySalaryCredit()));
                m.put("contributions", Codec.contributions(c));
                long half = monthly / 2 - c.employeeTotal();
                m.put("illustrativeTaxWholeMonthInSecondHalf", Money.format(rates.withholding()
                        .taxOn(Math.max(0L, half))));
                m.put("verifyNotice", Reports.VERIFY);
                sendJson(ex, 200, m);
            }
            default -> sendError(ex, 404, "no such endpoint: " + method + " " + path);
        }
    }

    /** Posted cut-offs are frozen before the file changes, so their figures stay as they were. */
    private void usePrintedTaxTable() throws IOException {
        Path file = Path.of(ratesPath);
        try {
            String text = RateFile.withPrintedTable(Files.readString(file, StandardCharsets.UTF_8));
            store.update(book -> book.freezePosted(rates));
            Store.save(file, text);
        } catch (IOException e) {
            throw new IllegalStateException("the rate file could not be changed, so the old table is still in use: " + e);
        }
        rates = RateFile.load(file);
    }

    private Map<String, Object> state() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("today", today().toString());
        m.put("dataFile", store.path().toString());
        m.put("rateFile", ratesPath);
        m.put("rates", Codec.ratesView(rates));
        m.put("employer", Codec.employer(store.read(Book::employer)));
        List<Object> people = new ArrayList<>();
        for (Employee e : store.read(Book::employees)) {
            Map<String, Object> em = Codec.employee(e);
            em.put("monthlyBasicSalaryText", Money.format(e.monthlyBasicSalary()));
            em.put("contributionBaseText", Money.format(e.contributionBase()));
            em.put("statutoryBaseText", Money.format(e.statutoryBase()));
            people.add(em);
        }
        m.put("employees", people);
        List<Object> runs = new ArrayList<>();
        for (Run r : store.read(Book::runs)) {
            Map<String, Object> rm = new LinkedHashMap<>();
            rm.put("period", r.period().key());
            rm.put("label", r.period().label());
            rm.put("posted", r.posted());
            rm.put("payDate", r.payDate() == null ? "" : r.payDate().toString());
            rm.put("count", r.entries().size());
            Register reg = store.read(book -> book.register(r.period(), rates));
            rm.put("net", Money.format(reg.totalNet()));
            runs.add(rm);
        }
        m.put("runs", runs);
        return m;
    }

    private Map<String, Object> payroll(Period p) {
        return store.read(book -> {
            Register reg = book.register(p, rates);
            Map<String, Object> m = Codec.registerView(reg, book.existingRun(p), book.ratesFor(p, rates),
                    book.changedSincePosting(p, rates));
            List<Object> missing = new ArrayList<>();
            Run run = book.existingRun(p);
            for (Employee e : book.activeEmployees()) {
                if (run == null || run.entry(e.id()) == null) {
                    missing.add(Map.of("id", e.id(), "name", e.name()));
                }
            }
            m.put("notOnPayroll", missing);
            return m;
        });
    }

    private static String require(Map<String, String> q, String key) {
        String v = q.get(key);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("the request needs a " + key);
        }
        return v;
    }

    private static Period period(Map<String, String> q) {
        return Period.parse(require(q, "period"));
    }

    private static YearMonth month(Map<String, String> q) {
        String s = require(q, "month").trim();
        if (!s.matches("\\d{4}-\\d{2}")) {
            throw new IllegalArgumentException("\"" + s + "\" is not a month (use 2026-03)");
        }
        return YearMonth.of(Integer.parseInt(s.substring(0, 4)), Integer.parseInt(s.substring(5)));
    }

    private static void attachment(HttpExchange ex, String name) {
        ex.getResponseHeaders().set("Content-Disposition",
                "attachment; filename=\"" + name.replaceAll("[^A-Za-z0-9._-]", "") + "\"");
    }

    // A page on another site could otherwise POST to this loopback port from the owner's browser.
    private static boolean sameOrigin(HttpExchange ex) {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        String host = ex.getRequestHeaders().getFirst("Host");
        if (origin == null) {
            return true;
        }
        return host != null && (origin.equals("http://" + host) || origin.equals("https://" + host));
    }

    private static Map<String, Object> body(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BODY) {
                    throw new IllegalArgumentException("request body too large");
                }
            }
            String s = out.toString(StandardCharsets.UTF_8);
            return s.isBlank() ? new HashMap<>() : Json.parseObject(s);
        }
    }

    static Map<String, String> query(String raw) {
        Map<String, String> q = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return q;
        }
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            String k = eq < 0 ? part : part.substring(0, eq);
            String v = eq < 0 ? "" : part.substring(eq + 1);
            q.put(URLDecoder.decode(k, StandardCharsets.UTF_8), URLDecoder.decode(v, StandardCharsets.UTF_8));
        }
        return q;
    }

    private static void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        send(ex, status, "application/json; charset=utf-8", Json.write(body));
    }

    private static void sendError(HttpExchange ex, int status, String message) throws IOException {
        sendJson(ex, status, Map.of("error", message == null ? "error" : message));
    }

    private static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        send(ex, status, type, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        var h = ex.getResponseHeaders();
        h.set("Content-Type", type);
        h.set("X-Content-Type-Options", "nosniff");
        h.set("Referrer-Policy", "no-referrer");
        h.set("Cache-Control", "no-store");
        h.set("X-Frame-Options", "DENY");
        boolean head = "HEAD".equals(ex.getRequestMethod());
        ex.sendResponseHeaders(status, head ? -1 : body.length);
        if (!head) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
    }
}
