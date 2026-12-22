import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Zero-dependency Java 21 single-file performance regression gate CLI.
 * Compares any two normalized JSON files conforming to perf/schema/perf-result.schema.json.
 *
 * Usage:
 *   java perf/RegressionGate.java <baseline.json> <candidate.json>
 *     [--max-p95-pct=10] [--max-p99-pct=15] [--max-error-pct=1.0] [--min-rps-pct=-10] [--out=diff.json]
 *
 * Exit codes:
 *   0 = PASS (all regression gates satisfied)
 *   1 = BREACH (one or more regression gates violated)
 *   2 = ERROR (invalid arguments, missing file, or malformed JSON)
 */
public final class RegressionGate {

    private static final double DEFAULT_MAX_P95_PCT = 10.0;
    private static final double DEFAULT_MAX_P99_PCT = 15.0;
    private static final double DEFAULT_MAX_ERROR_PCT = 1.0;
    private static final double DEFAULT_MIN_RPS_PCT = -10.0;

    public static void main(String[] args) {
        if (args.length < 2) {
            printUsage();
            System.exit(2);
        }

        Path baselinePath = Path.of(args[0]);
        Path candidatePath = Path.of(args[1]);
        double maxP95Pct = DEFAULT_MAX_P95_PCT;
        double maxP99Pct = DEFAULT_MAX_P99_PCT;
        double maxErrorPct = DEFAULT_MAX_ERROR_PCT;
        double minRpsPct = DEFAULT_MIN_RPS_PCT;
        Path outPath = null;

        for (int i = 2; i < args.length; i++) {
            String arg = args[i];
            try {
                if (arg.startsWith("--max-p95-pct=")) {
                    maxP95Pct = Double.parseDouble(arg.substring("--max-p95-pct=".length()));
                } else if (arg.startsWith("--max-p99-pct=")) {
                    maxP99Pct = Double.parseDouble(arg.substring("--max-p99-pct=".length()));
                } else if (arg.startsWith("--max-error-pct=")) {
                    maxErrorPct = Double.parseDouble(arg.substring("--max-error-pct=".length()));
                } else if (arg.startsWith("--min-rps-pct=")) {
                    minRpsPct = Double.parseDouble(arg.substring("--min-rps-pct=".length()));
                } else if (arg.startsWith("--out=")) {
                    outPath = Path.of(arg.substring("--out=".length()));
                } else if (arg.equals("--help") || arg.equals("-h")) {
                    printUsage();
                    System.exit(0);
                } else {
                    System.err.println("ERROR: Unknown option: " + arg);
                    printUsage();
                    System.exit(2);
                }
            } catch (NumberFormatException e) {
                System.err.println("ERROR: Invalid numeric value in option: " + arg);
                System.exit(2);
            }
        }

        Map<String, Object> baseline;
        Map<String, Object> candidate;
        try {
            baseline = asObject(new JsonParser(Files.readString(baselinePath, StandardCharsets.UTF_8)).parse(), "baseline root");
            candidate = asObject(new JsonParser(Files.readString(candidatePath, StandardCharsets.UTF_8)).parse(), "candidate root");
        } catch (IOException e) {
            System.err.println("ERROR: Failed to read input file: " + e.getMessage());
            System.exit(2);
            return;
        } catch (IllegalArgumentException e) {
            System.err.println("ERROR: Invalid JSON input: " + e.getMessage());
            System.exit(2);
            return;
        }

        Metrics base = extractMetrics(baseline, "baseline");
        Metrics cand = extractMetrics(candidate, "candidate");

        List<GateCheck> checks = new ArrayList<>();
        checks.add(checkLatency("p50 latency", "ms", base.p50, cand.p50, null, "INFO"));
        checks.add(checkLatency("p95 latency", "ms", base.p95, cand.p95, maxP95Pct, "GATE"));
        checks.add(checkLatency("p99 latency", "ms", base.p99, cand.p99, maxP99Pct, "GATE"));
        checks.add(checkThroughput("Throughput (RPS)", "req/s", base.rps, cand.rps, minRpsPct));
        checks.add(checkErrorRate("Error rate", "%", base.errorRate * 100.0, cand.errorRate * 100.0, maxErrorPct));
        checks.add(checkLatency("Apdex score", "", base.apdex, cand.apdex, null, "INFO"));

        List<EndpointDiff> endpointDiffs = compareEndpoints(baseline, candidate);

        boolean breached = checks.stream().anyMatch(c -> "BREACH".equals(c.status));
        String verdict = breached ? "BREACH" : "PASS";

        printReport(baselinePath, candidatePath, base, cand, checks, endpointDiffs,
                maxP95Pct, maxP99Pct, maxErrorPct, minRpsPct, verdict);

        if (outPath != null) {
            try {
                String json = buildDiffJson(baselinePath, candidatePath, base, cand, checks, endpointDiffs,
                        maxP95Pct, maxP99Pct, maxErrorPct, minRpsPct, verdict);
                if (outPath.getParent() != null) {
                    Files.createDirectories(outPath.getParent());
                }
                Files.writeString(outPath, json, StandardCharsets.UTF_8);
                System.out.println("Wrote diff report to: " + outPath);
            } catch (IOException e) {
                System.err.println("ERROR: Failed to write diff report: " + e.getMessage());
                System.exit(2);
            }
        }

        System.exit(breached ? 1 : 0);
    }

    private static void printUsage() {
        System.out.println("Usage: java perf/RegressionGate.java <baseline.json> <candidate.json> [options]");
        System.out.println("Options:");
        System.out.println("  --max-p95-pct=10      Max allowed p95 latency regression % (default: 10)");
        System.out.println("  --max-p99-pct=15      Max allowed p99 latency regression % (default: 15)");
        System.out.println("  --max-error-pct=1.0   Max allowed candidate error rate % (default: 1.0)");
        System.out.println("  --min-rps-pct=-10     Min allowed throughput delta % (default: -10)");
        System.out.println("  --out=diff.json       Optional output path for structured JSON diff");
    }

    private static Metrics extractMetrics(Map<String, Object> doc, String label) {
        Map<String, Object> meta = asObject(doc.get("metadata"), label + ".metadata");
        Map<String, Object> summary = asObject(doc.get("summary"), label + ".summary");
        Map<String, Object> lat = asObject(summary.get("latencyMs"), label + ".summary.latencyMs");
        return new Metrics(
                str(meta, "tool", "unknown"),
                str(meta, "commit", "unknown"),
                str(meta, "environment", "unknown"),
                num(summary, "totalRequests"),
                num(summary, "rps"),
                num(summary, "errorRate"),
                num(summary, "apdex"),
                num(lat, "avg"),
                num(lat, "p50"),
                num(lat, "p90"),
                num(lat, "p95"),
                num(lat, "p99"),
                num(lat, "max")
        );
    }

    private static GateCheck checkLatency(String metric, String unit, double base, double cand,
                                          Double maxPct, String mode) {
        double deltaAbs = cand - base;
        double deltaPct = base > 0 ? (deltaAbs / base) * 100.0 : (cand > 0 ? 100.0 : 0.0);
        String thresholdDesc = maxPct == null ? "info" : String.format(Locale.US, "<= %+.1f%%", maxPct);
        String status;
        if ("INFO".equals(mode) || maxPct == null) {
            status = "INFO";
        } else {
            status = deltaPct > maxPct ? "BREACH" : "PASS";
        }
        return new GateCheck(metric, unit, base, cand, deltaAbs, deltaPct, thresholdDesc, status);
    }

    private static GateCheck checkThroughput(String metric, String unit, double base, double cand, double minPct) {
        double deltaAbs = cand - base;
        double deltaPct = base > 0 ? (deltaAbs / base) * 100.0 : (cand >= 0 ? 0.0 : -100.0);
        String thresholdDesc = String.format(Locale.US, ">= %+.1f%%", minPct);
        String status = deltaPct < minPct ? "BREACH" : "PASS";
        return new GateCheck(metric, unit, base, cand, deltaAbs, deltaPct, thresholdDesc, status);
    }

    private static GateCheck checkErrorRate(String metric, String unit, double basePct, double candPct, double maxErrorPct) {
        double deltaAbs = candPct - basePct;
        double deltaPct = basePct > 0 ? (deltaAbs / basePct) * 100.0 : (candPct > 0 ? 100.0 : 0.0);
        String thresholdDesc = String.format(Locale.US, "<= %.2f%%", maxErrorPct);
        String status = candPct > maxErrorPct ? "BREACH" : "PASS";
        return new GateCheck(metric, unit, basePct, candPct, deltaAbs, deltaPct, thresholdDesc, status);
    }

    private static List<EndpointDiff> compareEndpoints(Map<String, Object> baseline, Map<String, Object> candidate) {
        Map<String, Map<String, Object>> baseMap = new LinkedHashMap<>();
        for (Object item : asArray(baseline.get("endpoints"))) {
            Map<String, Object> ep = asObject(item, "baseline.endpoints[]");
            baseMap.put(epKey(ep), ep);
        }
        List<EndpointDiff> diffs = new ArrayList<>();
        for (Object item : asArray(candidate.get("endpoints"))) {
            Map<String, Object> candEp = asObject(item, "candidate.endpoints[]");
            String key = epKey(candEp);
            Map<String, Object> baseEp = baseMap.get(key);
            if (baseEp == null) continue;
            double bP95 = num(baseEp, "p95");
            double cP95 = num(candEp, "p95");
            double bP99 = num(baseEp, "p99");
            double cP99 = num(candEp, "p99");
            double bErr = num(baseEp, "errorRate") * 100.0;
            double cErr = num(candEp, "errorRate") * 100.0;
            diffs.add(new EndpointDiff(
                    str(candEp, "method", "GET"),
                    str(candEp, "path", "/"),
                    str(candEp, "name", key),
                    bP95, cP95, pctDelta(bP95, cP95),
                    bP99, cP99, pctDelta(bP99, cP99),
                    bErr, cErr
            ));
        }
        return diffs;
    }

    private static String epKey(Map<String, Object> ep) {
        return str(ep, "method", "GET") + " " + str(ep, "path", "/");
    }

    private static double pctDelta(double base, double cand) {
        if (base <= 0) return cand > 0 ? 100.0 : 0.0;
        return ((cand - base) / base) * 100.0;
    }

    private static void printReport(Path baselinePath, Path candidatePath, Metrics base, Metrics cand,
                                    List<GateCheck> checks, List<EndpointDiff> endpointDiffs,
                                    double maxP95Pct, double maxP99Pct, double maxErrorPct, double minRpsPct,
                                    String verdict) {
        String sep = "+----------------------+------------+------------+------------+------------+------------+--------+";
        System.out.println("=================================================================================================");
        System.out.printf(Locale.US, "  NexusPay Performance Regression Gate  |  Verdict: %s%n", verdict);
        System.out.println("=================================================================================================");
        System.out.printf(Locale.US, "  Baseline  : %s  (tool=%s, commit=%s, env=%s)%n",
                baselinePath, base.tool, base.commit, base.environment);
        System.out.printf(Locale.US, "  Candidate : %s  (tool=%s, commit=%s, env=%s)%n",
                candidatePath, cand.tool, cand.commit, cand.environment);
        System.out.printf(Locale.US, "  Gates     : max p95=%+.1f%% | max p99=%+.1f%% | max err=%.2f%% | min RPS=%+.1f%%%n%n",
                maxP95Pct, maxP99Pct, maxErrorPct, minRpsPct);

        System.out.println(sep);
        System.out.println("| Metric               | Baseline   | Candidate  | Delta      | Delta %    | Gate       | Status |");
        System.out.println(sep);
        for (GateCheck c : checks) {
            System.out.printf(Locale.US, "| %-20s | %10s | %10s | %10s | %9s%% | %-10s | %-6s |%n",
                    truncate(c.metric, 20),
                    fmtVal(c.base, c.unit),
                    fmtVal(c.cand, c.unit),
                    fmtDelta(c.deltaAbs, c.unit),
                    String.format(Locale.US, "%+.2f", c.deltaPct),
                    truncate(c.thresholdDesc, 10),
                    c.status);
        }
        System.out.println(sep);

        if (!endpointDiffs.isEmpty()) {
            String epSep = "+---------+--------------------------------+-----------+-----------+----------+-----------+-----------+----------+";
            System.out.println("\nEndpoint Breakdown (p95 / p99 / error %):");
            System.out.println(epSep);
            System.out.println("| Method  | Path                           | Base p95  | Cand p95  | p95 %    | Base p99  | Cand p99  | Err %    |");
            System.out.println(epSep);
            for (EndpointDiff e : endpointDiffs) {
                System.out.printf(Locale.US, "| %-7s | %-30s | %7.1fms | %7.1fms | %+7.1f%% | %7.1fms | %7.1fms | %7.2f%% |%n",
                        truncate(e.method, 7),
                        truncate(e.path, 30),
                        e.baseP95, e.candP95, e.p95DeltaPct,
                        e.baseP99, e.candP99, e.candErrPct);
            }
            System.out.println(epSep);
        }
        System.out.println();
    }

    private static String fmtVal(double v, String unit) {
        if ("ms".equals(unit)) return String.format(Locale.US, "%.1fms", v);
        if ("%".equals(unit)) return String.format(Locale.US, "%.2f%%", v);
        if ("req/s".equals(unit)) return String.format(Locale.US, "%.1f", v);
        return String.format(Locale.US, "%.3f", v);
    }

    private static String fmtDelta(double v, String unit) {
        if ("ms".equals(unit)) return String.format(Locale.US, "%+.1fms", v);
        if ("%".equals(unit)) return String.format(Locale.US, "%+.2fpp", v);
        if ("req/s".equals(unit)) return String.format(Locale.US, "%+.1f", v);
        return String.format(Locale.US, "%+.3f", v);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    private static String buildDiffJson(Path baselinePath, Path candidatePath, Metrics base, Metrics cand,
                                        List<GateCheck> checks, List<EndpointDiff> endpointDiffs,
                                        double maxP95Pct, double maxP99Pct, double maxErrorPct, double minRpsPct,
                                        String verdict) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"verdict\": \"").append(verdict).append("\",\n");
        sb.append("  \"timestamp\": \"").append(Instant.now()).append("\",\n");
        sb.append("  \"baseline\": { \"file\": ").append(jsonStr(baselinePath.toString()))
                .append(", \"tool\": ").append(jsonStr(base.tool))
                .append(", \"commit\": ").append(jsonStr(base.commit))
                .append(", \"environment\": ").append(jsonStr(base.environment)).append(" },\n");
        sb.append("  \"candidate\": { \"file\": ").append(jsonStr(candidatePath.toString()))
                .append(", \"tool\": ").append(jsonStr(cand.tool))
                .append(", \"commit\": ").append(jsonStr(cand.commit))
                .append(", \"environment\": ").append(jsonStr(cand.environment)).append(" },\n");
        sb.append(String.format(Locale.US,
                "  \"thresholds\": { \"maxP95Pct\": %.2f, \"maxP99Pct\": %.2f, \"maxErrorPct\": %.2f, \"minRpsPct\": %.2f },\n",
                maxP95Pct, maxP99Pct, maxErrorPct, minRpsPct));
        sb.append("  \"checks\": [\n");
        for (int i = 0; i < checks.size(); i++) {
            GateCheck c = checks.get(i);
            sb.append(String.format(Locale.US,
                    "    { \"metric\": %s, \"unit\": %s, \"baseline\": %.4f, \"candidate\": %.4f, \"delta\": %.4f, \"deltaPct\": %.2f, \"threshold\": %s, \"status\": %s }%s\n",
                    jsonStr(c.metric), jsonStr(c.unit), c.base, c.cand, c.deltaAbs, c.deltaPct,
                    jsonStr(c.thresholdDesc), jsonStr(c.status), (i + 1 < checks.size() ? "," : "")));
        }
        sb.append("  ],\n");
        sb.append("  \"endpoints\": [\n");
        for (int i = 0; i < endpointDiffs.size(); i++) {
            EndpointDiff e = endpointDiffs.get(i);
            sb.append(String.format(Locale.US,
                    "    { \"method\": %s, \"path\": %s, \"name\": %s, \"baseP95\": %.2f, \"candP95\": %.2f, \"p95DeltaPct\": %.2f, \"baseP99\": %.2f, \"candP99\": %.2f, \"p99DeltaPct\": %.2f, \"baseErrPct\": %.3f, \"candErrPct\": %.3f }%s\n",
                    jsonStr(e.method), jsonStr(e.path), jsonStr(e.name),
                    e.baseP95, e.candP95, e.p95DeltaPct,
                    e.baseP99, e.candP99, e.p99DeltaPct,
                    e.baseErrPct, e.candErrPct, (i + 1 < endpointDiffs.size() ? "," : "")));
        }
        sb.append("  ]\n");
        sb.append("}\n");
        return sb.toString();
    }

    private static String jsonStr(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (ch < 0x20) sb.append(String.format(Locale.US, "\\u%04x", (int) ch));
                    else sb.append(ch);
                }
            }
        }
        return sb.append('"').toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Object obj, String ctx) {
        if (!(obj instanceof Map<?, ?> m)) {
            throw new IllegalArgumentException("Expected JSON object for " + ctx);
        }
        return (Map<String, Object>) m;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asArray(Object obj) {
        if (obj == null) return List.of();
        if (obj instanceof List<?> list) return (List<Object>) list;
        return List.of();
    }

    private static double num(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val instanceof Number n) return n.doubleValue();
        throw new IllegalArgumentException("Missing or non-numeric field: " + key);
    }

    private static String str(Map<String, Object> map, String key, String fallback) {
        Object val = map.get(key);
        return val instanceof String s ? s : fallback;
    }

    private record Metrics(String tool, String commit, String environment, double totalRequests,
                           double rps, double errorRate, double apdex, double avg,
                           double p50, double p90, double p95, double p99, double max) {}

    private record GateCheck(String metric, String unit, double base, double cand,
                             double deltaAbs, double deltaPct, String thresholdDesc, String status) {}

    private record EndpointDiff(String method, String path, String name,
                                double baseP95, double candP95, double p95DeltaPct,
                                double baseP99, double candP99, double p99DeltaPct,
                                double baseErrPct, double candErrPct) {}

    /**
     * Minimal RFC 8259 recursive-descent JSON parser (zero dependencies).
     */
    private static final class JsonParser {
        private final String src;
        private int pos;

        JsonParser(String src) {
            this.src = src;
        }

        Object parse() {
            skipWs();
            Object value = parseValue();
            skipWs();
            if (pos != src.length()) {
                throw new IllegalArgumentException("Unexpected trailing content at position " + pos);
            }
            return value;
        }

        private Object parseValue() {
            skipWs();
            if (pos >= src.length()) {
                throw new IllegalArgumentException("Unexpected end of JSON input");
            }
            char c = src.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> parseLiteral("true", Boolean.TRUE);
                case 'f' -> parseLiteral("false", Boolean.FALSE);
                case 'n' -> parseLiteral("null", null);
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) yield parseNumber();
                    throw new IllegalArgumentException("Unexpected character '" + c + "' at position " + pos);
                }
            };
        }

        private Map<String, Object> parseObject() {
            expect('{');
            Map<String, Object> map = new LinkedHashMap<>();
            skipWs();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (true) {
                skipWs();
                String key = parseString();
                skipWs();
                expect(':');
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                if (peek(',')) {
                    pos++;
                } else if (peek('}')) {
                    pos++;
                    return map;
                } else {
                    throw new IllegalArgumentException("Expected ',' or '}' at position " + pos);
                }
            }
        }

        private List<Object> parseArray() {
            expect('[');
            List<Object> list = new ArrayList<>();
            skipWs();
            if (peek(']')) {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipWs();
                if (peek(',')) {
                    pos++;
                } else if (peek(']')) {
                    pos++;
                    return list;
                } else {
                    throw new IllegalArgumentException("Expected ',' or ']' at position " + pos);
                }
            }
        }

        private String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= src.length()) {
                        throw new IllegalArgumentException("Unterminated escape sequence");
                    }
                    char e = src.charAt(pos++);
                    switch (e) {
                        case '"', '\\', '/' -> sb.append(e);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > src.length()) {
                                throw new IllegalArgumentException("Incomplete unicode escape at position " + pos);
                            }
                            String hex = src.substring(pos, pos + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            pos += 4;
                        }
                        default -> throw new IllegalArgumentException("Invalid escape '\\" + e + "' at position " + pos);
                    }
                } else if (c < 0x20) {
                    throw new IllegalArgumentException("Unescaped control character at position " + (pos - 1));
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private Number parseNumber() {
            int start = pos;
            if (peek('-')) pos++;
            if (pos >= src.length()) throw new IllegalArgumentException("Invalid number at position " + start);
            if (src.charAt(pos) == '0') {
                pos++;
            } else if (src.charAt(pos) >= '1' && src.charAt(pos) <= '9') {
                while (pos < src.length() && isDigit(src.charAt(pos))) pos++;
            } else {
                throw new IllegalArgumentException("Invalid number at position " + start);
            }
            if (pos < src.length() && src.charAt(pos) == '.') {
                pos++;
                if (pos >= src.length() || !isDigit(src.charAt(pos))) {
                    throw new IllegalArgumentException("Invalid fractional number at position " + start);
                }
                while (pos < src.length() && isDigit(src.charAt(pos))) pos++;
            }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                pos++;
                if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) pos++;
                if (pos >= src.length() || !isDigit(src.charAt(pos))) {
                    throw new IllegalArgumentException("Invalid exponent at position " + start);
                }
                while (pos < src.length() && isDigit(src.charAt(pos))) pos++;
            }
            return Double.parseDouble(src.substring(start, pos));
        }

        private Object parseLiteral(String literal, Object value) {
            if (src.startsWith(literal, pos)) {
                pos += literal.length();
                return value;
            }
            throw new IllegalArgumentException("Expected '" + literal + "' at position " + pos);
        }

        private void skipWs() {
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++;
                else break;
            }
        }

        private boolean peek(char c) {
            return pos < src.length() && src.charAt(pos) == c;
        }

        private void expect(char c) {
            if (!peek(c)) {
                throw new IllegalArgumentException("Expected '" + c + "' at position " + pos);
            }
            pos++;
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }
    }
}
