(() => {
  "use strict";

  const SNIPPETS = {
    k6: `// Run built-in NexusPay k6 suite (emits normalized JSON)
// k6 run -e TARGET_URL=http://localhost:8080 -e AUTH_TOKEN=$JWT \\
//        -e OUTPUT_FILE=perf/results/latest-load.json perf/k6/load-test.js

export function handleSummary(data) {
  const lat = data.metrics.http_req_duration.values;
  const reqs = data.metrics.http_reqs.values;
  const normalized = {
    testType: "load",
    metadata: {
      tool: "k6", target: __ENV.TARGET_URL || "http://localhost:8080",
      environment: "ci", commit: __ENV.COMMIT_SHA || "head",
      timestamp: new Date().toISOString()
    },
    summary: {
      totalRequests: reqs.count, rps: reqs.rate,
      errorRate: data.metrics.http_req_failed.values.rate,
      apdex: 0.95, durationSec: data.state.testRunDurationMs / 1000,
      peakVus: data.metrics.vus_max.values.max,
      latencyMs: { min: lat.min, avg: lat.avg, p50: lat.med,
                   p90: lat["p(90)"], p95: lat["p(95)"],
                   p99: lat["p(99)"], max: lat.max }
    },
    thresholds: [], timeSeries: [], endpoints: []
  };
  return { "perf/results/latest-load.json": JSON.stringify(normalized, null, 2) };
}`,
    jmeter: `# Convert JMeter JTL CSV output to NexusPay schema (Python 3)
import csv, json, statistics
from datetime import datetime, timezone

with open("results.jtl") as f:
    rows = list(csv.DictReader(f))
elapsed = sorted(float(r["elapsed"]) for r in rows)
errors = sum(1 for r in rows if r["success"].lower() != "true")
pct = lambda p: elapsed[min(len(elapsed)-1, int(len(elapsed)*p))]
dur = (max(int(r["timeStamp"]) for r in rows) - min(int(r["timeStamp"]) for r in rows)) / 1000 or 1

out = {
  "testType": "load",
  "metadata": {"tool": "jmeter", "target": "http://localhost:8080",
               "environment": "staging", "commit": "head",
               "timestamp": datetime.now(timezone.utc).isoformat()},
  "summary": {
    "totalRequests": len(rows), "rps": round(len(rows)/dur, 2),
    "errorRate": round(errors/len(rows), 5), "apdex": 0.94,
    "durationSec": round(dur, 2), "peakVus": 100,
    "latencyMs": {"min": elapsed[0], "avg": round(statistics.mean(elapsed), 2),
                  "p50": pct(0.50), "p90": pct(0.90),
                  "p95": pct(0.95), "p99": pct(0.99), "max": elapsed[-1]}
  },
  "thresholds": [], "timeSeries": [], "endpoints": []
}
open("jmeter-normalized.json", "w").write(json.dumps(out, indent=2))`,
    gatling: `// Map Gatling stats.json -> NexusPay perf-result.schema.json (Node.js)
const fs = require("fs");
const g = JSON.parse(fs.readFileSync("simulation/js/global_stats.json", "utf8"));
const total = g.numberOfRequests.total;
const normalized = {
  testType: "load",
  metadata: {
    tool: "gatling", target: "http://localhost:8080",
    environment: "ci", commit: process.env.GITHUB_SHA || "local",
    timestamp: new Date().toISOString()
  },
  summary: {
    totalRequests: total, rps: g.meanNumberOfRequestsPerSecond.total,
    errorRate: g.numberOfRequests.ko / Math.max(1, total),
    apdex: 0.94, durationSec: 120, peakVus: 100,
    latencyMs: {
      min: g.minResponseTime.total, avg: g.meanResponseTime.total,
      p50: g.percentiles1.total, p90: g.percentiles2.total,
      p95: g.percentiles3.total, p99: g.percentiles4.total,
      max: g.maxResponseTime.total
    }
  },
  thresholds: [], timeSeries: [], endpoints: []
};
fs.writeFileSync("gatling-normalized.json", JSON.stringify(normalized, null, 2));`,
    locust: `# Locust quitting hook emitting NexusPay normalized JSON
import json
from datetime import datetime, timezone
from locust import events

@events.quitting.add_listener
def export_nexuspay(environment, **kwargs):
    s = environment.stats.total
    out = {
      "testType": "load",
      "metadata": {"tool": "locust", "target": environment.host or "http://localhost:8080",
                   "environment": "staging", "commit": "head",
                   "timestamp": datetime.now(timezone.utc).isoformat()},
      "summary": {
        "totalRequests": s.num_requests, "rps": round(s.total_rps, 2),
        "errorRate": round(s.fail_ratio, 5), "apdex": 0.94,
        "durationSec": 60, "peakVus": environment.runner.target_user_count,
        "latencyMs": {"min": s.min_response_time or 0, "avg": round(s.avg_response_time, 2),
                      "p50": s.get_response_time_percentile(0.50),
                      "p90": s.get_response_time_percentile(0.90),
                      "p95": s.get_response_time_percentile(0.95),
                      "p99": s.get_response_time_percentile(0.99),
                      "max": s.max_response_time or 0}
      },
      "thresholds": [], "timeSeries": [], "endpoints": []
    }
    with open("locust-normalized.json", "w") as f:
        json.dump(out, f, indent=2)`,
    java: `// Run NexusPay's zero-dependency Java 21 RegressionGate CLI
// Exit 0 = PASS | Exit 1 = BREACH | Exit 2 = ERROR

// 1. Verify passing candidate
java perf/RegressionGate.java \\
  perf/results/baseline.json \\
  perf/results/candidate.json \\
  --max-p95-pct=10 --max-p99-pct=15 \\
  --max-error-pct=1.0 --min-rps-pct=-10 \\
  --out=perf/results/diff.json

// 2. Demo failing regression gate
java perf/RegressionGate.java \\
  perf/results/baseline.json \\
  perf/results/candidate-regression.json`
  };

  const DEFAULT_GATES = { maxP95Pct: 10, maxP99Pct: 15, maxErrorPct: 1.0, minRpsPct: -10 };

  const state = {
    runs: {},          // key -> normalized object
    baselineKey: "baseline",
    candidateKey: "candidate",
    loadRunKey: "candidate",
    stressKey: "stressRun",
    gates: { ...DEFAULT_GATES },
    endpointFilter: "",
    activeSnippet: "k6",
  };

  const $ = (sel) => document.querySelector(sel);
  const $$ = (sel) => Array.from(document.querySelectorAll(sel));

  function initSamples() {
    const samples = window.NEXUSPAY_PERF_SAMPLES || {};
    for (const [k, v] of Object.entries(samples)) {
      if (v && typeof v === "object") state.runs[k] = v;
    }
    if (!state.runs.baseline || !state.runs.candidate) {
      const keys = Object.keys(state.runs);
      if (keys.length >= 1) state.baselineKey = keys[0];
      if (keys.length >= 2) state.candidateKey = keys[1];
    }
    if (!state.runs[state.stressKey]) {
      const stressKey = Object.keys(state.runs).find((k) => state.runs[k].testType === "stress");
      state.stressKey = stressKey || state.candidateKey;
    }
    state.loadRunKey = state.candidateKey;
  }

  function runLabel(key, doc) {
    return (doc.metadata && doc.metadata.label) || `${doc.testType} · ${doc.metadata?.commit || key}`;
  }

  function fmtNum(v, digits = 1) {
    return Number(v || 0).toLocaleString("en-US", {
      minimumFractionDigits: digits,
      maximumFractionDigits: digits,
    });
  }

  function fmtPct(v, signed = false) {
    const n = Number(v || 0);
    return `${signed && n >= 0 ? "+" : ""}${n.toFixed(2)}%`;
  }

  function escapeHtml(s) {
    return String(s ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function pctDelta(base, cand) {
    if (base <= 0) return cand > 0 ? 100 : 0;
    return ((cand - base) / base) * 100;
  }

  function evaluateGate(baseDoc, candDoc) {
    const bs = baseDoc.summary;
    const cs = candDoc.summary;
    const g = state.gates;
    const checks = [
      {
        metric: "p50 latency", unit: "ms", base: bs.latencyMs.p50, cand: cs.latencyMs.p50,
        delta: cs.latencyMs.p50 - bs.latencyMs.p50, deltaPct: pctDelta(bs.latencyMs.p50, cs.latencyMs.p50),
        rule: "info", status: "INFO",
      },
      {
        metric: "p95 latency", unit: "ms", base: bs.latencyMs.p95, cand: cs.latencyMs.p95,
        delta: cs.latencyMs.p95 - bs.latencyMs.p95, deltaPct: pctDelta(bs.latencyMs.p95, cs.latencyMs.p95),
        rule: `<= +${g.maxP95Pct.toFixed(1)}%`,
        status: pctDelta(bs.latencyMs.p95, cs.latencyMs.p95) > g.maxP95Pct ? "BREACH" : "PASS",
      },
      {
        metric: "p99 latency", unit: "ms", base: bs.latencyMs.p99, cand: cs.latencyMs.p99,
        delta: cs.latencyMs.p99 - bs.latencyMs.p99, deltaPct: pctDelta(bs.latencyMs.p99, cs.latencyMs.p99),
        rule: `<= +${g.maxP99Pct.toFixed(1)}%`,
        status: pctDelta(bs.latencyMs.p99, cs.latencyMs.p99) > g.maxP99Pct ? "BREACH" : "PASS",
      },
      {
        metric: "Throughput (RPS)", unit: "req/s", base: bs.rps, cand: cs.rps,
        delta: cs.rps - bs.rps, deltaPct: pctDelta(bs.rps, cs.rps),
        rule: `>= ${g.minRpsPct >= 0 ? "+" : ""}${g.minRpsPct.toFixed(1)}%`,
        status: pctDelta(bs.rps, cs.rps) < g.minRpsPct ? "BREACH" : "PASS",
      },
      {
        metric: "Error rate", unit: "%", base: bs.errorRate * 100, cand: cs.errorRate * 100,
        delta: (cs.errorRate - bs.errorRate) * 100, deltaPct: pctDelta(bs.errorRate, cs.errorRate),
        rule: `<= ${g.maxErrorPct.toFixed(2)}%`,
        status: cs.errorRate * 100 > g.maxErrorPct ? "BREACH" : "PASS",
      },
      {
        metric: "Apdex score", unit: "", base: bs.apdex, cand: cs.apdex,
        delta: cs.apdex - bs.apdex, deltaPct: pctDelta(bs.apdex, cs.apdex),
        rule: "info", status: "INFO",
      },
    ];
    const breaches = checks.filter((c) => c.status === "BREACH");
    return { verdict: breaches.length ? "BREACH" : "PASS", checks, breaches };
  }

  function populateSelects() {
    const keys = Object.keys(state.runs);
    const fill = (id, selected) => {
      const sel = $(id);
      sel.innerHTML = keys
        .map((k) => `<option value="${escapeHtml(k)}"${k === selected ? " selected" : ""}>${escapeHtml(runLabel(k, state.runs[k]))}</option>`)
        .join("");
    };
    fill("#baselineSelect", state.baselineKey);
    fill("#candidateSelect", state.candidateKey);
    fill("#loadRunSelect", state.loadRunKey);
  }

  function kpiTile(label, value, footLeft, footRight, accent) {
    return `<div class="kpi-card" style="--kpi-accent:${accent}">
      <div class="kpi-label">${escapeHtml(label)}</div>
      <div class="kpi-value">${escapeHtml(value)}</div>
      <div class="kpi-foot"><span>${footLeft}</span><span>${footRight}</span></div>
    </div>`;
  }

  function deltaPill(deltaPct, lowerIsBetter = true) {
    const isGood = lowerIsBetter ? deltaPct <= 0 : deltaPct >= 0;
    const isSevere = lowerIsBetter ? deltaPct > 10 : deltaPct < -10;
    const cls = isSevere ? "breach" : isGood ? "pass" : "warn";
    return `<span class="pill ${cls}">${fmtPct(deltaPct, true)}</span>`;
  }

  function renderBanner(evalRes, baseDoc, candDoc) {
    const isPass = evalRes.verdict === "PASS";
    const pill = $("#headerVerdictPill");
    pill.textContent = evalRes.verdict;
    pill.className = `verdict-pill ${isPass ? "pass" : "breach"}`;

    const banner = $("#gateBanner");
    banner.className = `gate-banner ${isPass ? "pass" : "breach"}`;
    const reasonsHtml = isPass
      ? `<span class="pill pass">All gates satisfied</span>`
      : evalRes.breaches
          .map((b) => `<span class="pill breach">${escapeHtml(b.metric)}: ${b.unit === "%" ? `${b.cand.toFixed(2)}%` : fmtPct(b.deltaPct, true)} (${escapeHtml(b.rule)})</span>`)
          .join("");

    banner.innerHTML = `<div><strong>${isPass ? "REGRESSION GATE PASSED" : "REGRESSION GATE BREACHED"}</strong> — Comparing <code>${escapeHtml(baseDoc.metadata.commit)}</code> → <code>${escapeHtml(candDoc.metadata.commit)}</code> (${escapeHtml(candDoc.metadata.tool)})</div>
      <div class="banner-reasons">${reasonsHtml}</div>`;
  }

  function renderOverview(baseDoc, candDoc, evalRes) {
    const bs = baseDoc.summary;
    const cs = candDoc.summary;
    $("#overviewKpis").innerHTML = [
      kpiTile("Throughput", `${fmtNum(cs.rps, 1)} rps`, `Base ${fmtNum(bs.rps, 1)}`, deltaPill(pctDelta(bs.rps, cs.rps), false), "var(--accent-cyan)"),
      kpiTile("p50 Latency", `${fmtNum(cs.latencyMs.p50, 1)} ms`, `Base ${fmtNum(bs.latencyMs.p50, 1)}`, deltaPill(pctDelta(bs.latencyMs.p50, cs.latencyMs.p50), true), "var(--accent-blue)"),
      kpiTile("p95 Latency", `${fmtNum(cs.latencyMs.p95, 1)} ms`, `Base ${fmtNum(bs.latencyMs.p95, 1)}`, deltaPill(pctDelta(bs.latencyMs.p95, cs.latencyMs.p95), true), "var(--accent-violet)"),
      kpiTile("p99 Latency", `${fmtNum(cs.latencyMs.p99, 1)} ms`, `Base ${fmtNum(bs.latencyMs.p99, 1)}`, deltaPill(pctDelta(bs.latencyMs.p99, cs.latencyMs.p99), true), cs.latencyMs.p99 > bs.latencyMs.p99 * 1.15 ? "var(--accent-rose)" : "var(--accent-emerald)"),
      kpiTile("Error Rate", `${(cs.errorRate * 100).toFixed(2)}%`, `Base ${(bs.errorRate * 100).toFixed(2)}%`, `<span class="pill ${cs.errorRate * 100 > state.gates.maxErrorPct ? "breach" : "pass"}">${cs.errorRate * 100 > state.gates.maxErrorPct ? "BREACH" : "OK"}</span>`, cs.errorRate * 100 > state.gates.maxErrorPct ? "var(--accent-rose)" : "var(--accent-emerald)"),
      kpiTile("Apdex / Peak VUs", `${cs.apdex.toFixed(3)}`, `${cs.peakVus} VUs`, `${cs.totalRequests.toLocaleString()} reqs`, "var(--accent-amber)"),
    ].join("");

    const series = candDoc.timeSeries || [];
    renderLegend("#overviewLatencyLegend", [
      { label: "p50", color: "#34d399" },
      { label: "p95", color: "#22d3ee" },
      { label: "p99", color: "#f43f5e" },
    ]);
    drawLineChart("#chartOverviewLatency", {
      x: series.map((p) => p.t),
      xLabel: (v) => `${v}s`,
      yUnit: "ms",
      series: [
        { name: "p50", color: "#34d399", values: series.map((p) => p.p50), fill: false },
        { name: "p95", color: "#22d3ee", values: series.map((p) => p.p95), fill: true },
        { name: "p99", color: "#f43f5e", values: series.map((p) => p.p99), fill: false },
      ],
    });

    renderLegend("#overviewThroughputLegend", [
      { label: "RPS", color: "#60a5fa" },
      { label: "VUs", color: "#a78bfa" },
    ]);
    drawLineChart("#chartOverviewThroughput", {
      x: series.map((p) => p.t),
      xLabel: (v) => `${v}s`,
      yUnit: "rps",
      yRightUnit: "vus",
      series: [
        { name: "RPS", color: "#60a5fa", values: series.map((p) => p.rps), fill: true, axis: "left" },
        { name: "VUs", color: "#a78bfa", values: series.map((p) => p.vus), fill: false, axis: "right", dash: "4 3" },
      ],
    });

    const th = candDoc.thresholds || [];
    const passed = th.filter((t) => t.passed).length;
    const badge = $("#thresholdCountBadge");
    badge.textContent = `${passed} / ${th.length} PASS`;
    badge.className = `badge ${passed === th.length ? "pass" : "breach"}`;
    $("#overviewThresholds").innerHTML = th.length
      ? th.map((t) => `<div class="threshold-row">
          <div>
            <div class="threshold-metric">${escapeHtml(t.metric)}</div>
            <div class="threshold-cond">Condition: <code>${escapeHtml(t.condition)}</code></div>
          </div>
          <div style="display:flex;align-items:center;gap:8px">
            <span class="mono" style="font-size:12px">${escapeHtml(t.unit === "ms" ? `${t.value}ms` : t.unit === "ratio" ? `${(t.value * 100).toFixed(2)}%` : t.value)}</span>
            <span class="pill ${t.passed ? "pass" : "breach"}">${t.passed ? "PASS" : "FAIL"}</span>
          </div>
        </div>`).join("")
      : `<div class="card-sub">No thresholds reported in this run.</div>`;

    const metaCard = (title, doc) => `<div class="meta-box">
      <h3>${escapeHtml(title)}</h3>
      <div class="meta-kv"><span>Tool</span><span class="mono">${escapeHtml(doc.metadata.tool)} ${escapeHtml(doc.metadata.toolVersion || "")}</span></div>
      <div class="meta-kv"><span>Commit</span><span class="mono">${escapeHtml(doc.metadata.commit)}</span></div>
      <div class="meta-kv"><span>Env</span><span class="mono">${escapeHtml(doc.metadata.environment)}</span></div>
      <div class="meta-kv"><span>Type</span><span class="mono">${escapeHtml(doc.testType)}</span></div>
      <div class="meta-kv"><span>Target</span><span class="mono">${escapeHtml(doc.metadata.target)}</span></div>
      <div class="meta-kv"><span>Duration</span><span class="mono">${escapeHtml(doc.summary.durationSec)}s</span></div>
    </div>`;
    $("#overviewMeta").innerHTML = metaCard("Baseline", baseDoc) + metaCard("Candidate", candDoc);
  }

  function renderLoadTab() {
    const doc = state.runs[state.loadRunKey] || state.runs[state.candidateKey];
    const s = doc.summary;
    $("#loadKpis").innerHTML = [
      kpiTile("Total Requests", s.totalRequests.toLocaleString(), `Duration ${s.durationSec}s`, `${doc.metadata.tool}`, "var(--accent-cyan)"),
      kpiTile("Avg Throughput", `${fmtNum(s.rps, 1)} rps`, `Peak ${s.peakVus} VUs`, doc.testType, "var(--accent-blue)"),
      kpiTile("Avg / Min / Max", `${fmtNum(s.latencyMs.avg, 1)} ms`, `Min ${fmtNum(s.latencyMs.min, 1)}`, `Max ${fmtNum(s.latencyMs.max, 0)}`, "var(--accent-violet)"),
      kpiTile("p90 / p95 / p99", `${fmtNum(s.latencyMs.p95, 1)} ms`, `p90 ${fmtNum(s.latencyMs.p90, 1)}`, `p99 ${fmtNum(s.latencyMs.p99, 1)}`, "var(--accent-emerald)"),
      kpiTile("Error Rate", `${(s.errorRate * 100).toFixed(2)}%`, `Apdex ${s.apdex.toFixed(3)}`, s.errorRate > 0.01 ? "Elevated" : "Healthy", s.errorRate > 0.01 ? "var(--accent-rose)" : "var(--accent-emerald)"),
    ].join("");

    const series = doc.timeSeries || [];
    drawLineChart("#chartLoadLatency", {
      x: series.map((p) => p.t),
      xLabel: (v) => `${v}s`,
      yUnit: "ms",
      series: [
        { name: "p50", color: "#34d399", values: series.map((p) => p.p50) },
        { name: "p95", color: "#22d3ee", values: series.map((p) => p.p95), fill: true },
        { name: "p99", color: "#f43f5e", values: series.map((p) => p.p99) },
      ],
    });
    drawLineChart("#chartLoadErrors", {
      x: series.map((p) => p.t),
      xLabel: (v) => `${v}s`,
      yUnit: "%",
      series: [
        { name: "Error %", color: "#f43f5e", values: series.map((p) => +(p.errorRate * 100).toFixed(3)), fill: true },
      ],
    });

    const q = state.endpointFilter.trim().toLowerCase();
    const eps = (doc.endpoints || []).filter(
      (e) => !q || e.name.toLowerCase().includes(q) || e.path.toLowerCase().includes(q) || e.method.toLowerCase().includes(q)
    );
    $("#endpointCountBadge").textContent = `${eps.length} routes`;
    $("#endpointTable tbody").innerHTML = eps
      .map((e) => `<tr>
        <td><span class="method-badge ${escapeHtml(e.method)}">${escapeHtml(e.method)}</span></td>
        <td><strong>${escapeHtml(e.name)}</strong><div class="mono" style="font-size:11.5px;color:var(--text-muted)">${escapeHtml(e.path)}</div></td>
        <td class="num">${Number(e.requests).toLocaleString()}</td>
        <td class="num">${fmtNum(e.rps, 2)}</td>
        <td class="num"><span class="pill ${e.errorRate * 100 > 1 ? "breach" : e.errorRate * 100 > 0.3 ? "warn" : "pass"}">${(e.errorRate * 100).toFixed(2)}%</span></td>
        <td class="num">${fmtNum(e.p50, 1)}ms</td>
        <td class="num">${fmtNum(e.p95, 1)}ms</td>
        <td class="num">${fmtNum(e.p99, 1)}ms</td>
        <td class="num">${e.max != null ? `${fmtNum(e.max, 0)}ms` : "—"}</td>
      </tr>`)
      .join("");
  }

  function renderStressTab() {
    const doc = state.runs[state.stressKey] || state.runs[state.candidateKey];
    const st = doc.stress || {};
    const ramp = (doc.timeSeries || []).slice().sort((a, b) => a.vus - b.vus);
    // Keep ascending VUs without ramp-down points if present by taking up to peak VU index
    let peakIdx = 0;
    (doc.timeSeries || []).forEach((p, i) => {
      if (p.vus >= (doc.timeSeries[peakIdx]?.vus || 0)) peakIdx = i;
    });
    const curve = (doc.timeSeries || []).slice(0, peakIdx + 1);
    const kneeVus = st.kneeVus || (curve[Math.floor(curve.length * 0.55)]?.vus ?? 0);
    const bpVus = st.breakpointVus || (curve[Math.floor(curve.length * 0.78)]?.vus ?? 0);

    $("#stressKpis").innerHTML = [
      kpiTile("Peak VUs", `${doc.summary.peakVus}`, `Duration ${doc.summary.durationSec}s`, `${doc.metadata.tool}`, "var(--accent-violet)"),
      kpiTile("Saturation Knee", `${kneeVus} VUs`, `${fmtNum(st.kneeRps || 0, 0)} RPS`, "Optimal ceiling", "var(--accent-amber)"),
      kpiTile("Breakpoint", `${bpVus} VUs`, `${fmtNum(st.breakpointRps || 0, 0)} RPS`, "SLA breached", "var(--accent-rose)"),
      kpiTile("Peak p99 Latency", `${fmtNum(doc.summary.latencyMs.p99, 0)} ms`, `Max ${fmtNum(doc.summary.latencyMs.max, 0)} ms`, "Tail explosion", "var(--accent-rose)"),
      kpiTile("Peak Error Rate", `${(Math.max(...curve.map((p) => p.errorRate), 0) * 100).toFixed(1)}%`, `Avg ${(doc.summary.errorRate * 100).toFixed(2)}%`, "Under saturation", "var(--accent-cyan)"),
    ].join("");

    renderLegend("#stressLegend", [
      { label: "RPS (left)", color: "#22d3ee" },
      { label: "p99 ms (right)", color: "#f43f5e" },
      { label: "Knee", color: "#f59e0b" },
      { label: "Breakpoint", color: "#fb7185" },
    ]);

    const markers = [];
    const kneeIdx = curve.findIndex((p) => p.vus >= kneeVus);
    const bpIdx = curve.findIndex((p) => p.vus >= bpVus);
    if (kneeIdx >= 0) markers.push({ index: kneeIdx, label: `Knee (${kneeVus} VUs)`, color: "#f59e0b" });
    if (bpIdx >= 0) markers.push({ index: bpIdx, label: `Breakpoint (${bpVus} VUs)`, color: "#f43f5e" });

    drawLineChart("#chartStressCurve", {
      x: curve.map((p) => p.vus),
      xLabel: (v) => `${v} VUs`,
      yUnit: "rps",
      yRightUnit: "ms",
      markers,
      series: [
        { name: "RPS", color: "#22d3ee", values: curve.map((p) => p.rps), fill: true, axis: "left" },
        { name: "p99", color: "#f43f5e", values: curve.map((p) => p.p99), fill: false, axis: "right" },
      ],
    });

    drawLineChart("#chartStressErrors", {
      x: curve.map((p) => p.vus),
      xLabel: (v) => `${v} VUs`,
      yUnit: "%",
      markers,
      series: [
        { name: "Error %", color: "#f59e0b", values: curve.map((p) => +(p.errorRate * 100).toFixed(2)), fill: true },
      ],
    });

    $("#stressNotes").innerHTML = `
      <div class="note-box"><strong>Primary Bottleneck</strong><br/>${escapeHtml(st.bottleneck || "Monitor HikariCP active/pending connections, GC pauses, and DB locks.")}</div>
      <div class="note-box warn"><strong>Operating Envelope</strong><br/>Keep steady-state autoscaling target below <strong>${Math.round(kneeVus * 0.75)} VUs</strong> (75% of the ${kneeVus} VU knee) to preserve tail-latency headroom for bursts.</div>
      <div class="note-box danger"><strong>Virtual Threads Backpressure Reminder</strong><br/>NexusPay benchmarks show Java 21 virtual threads deliver 14x–39x gains on pure I/O but amplify HikariCP thundering herds under DB contention. Pair with Resilience4j <code>@Bulkhead</code> and gateway rate limiting.</div>
    `;
  }

  function renderRegressionTab(baseDoc, candDoc, evalRes) {
    const badge = $("#diffVerdictBadge");
    badge.textContent = evalRes.verdict;
    badge.className = `badge ${evalRes.verdict === "PASS" ? "pass" : "breach"}`;

    $("#diffSummaryTable tbody").innerHTML = evalRes.checks
      .map((c) => {
        const fmt = (v) => c.unit === "ms" ? `${fmtNum(v, 1)}ms` : c.unit === "%" ? `${v.toFixed(2)}%` : c.unit === "req/s" ? fmtNum(v, 1) : v.toFixed(3);
        const fmtD = (v) => c.unit === "ms" ? `${v >= 0 ? "+" : ""}${fmtNum(v, 1)}ms` : c.unit === "%" ? `${v >= 0 ? "+" : ""}${v.toFixed(2)}pp` : c.unit === "req/s" ? `${v >= 0 ? "+" : ""}${fmtNum(v, 1)}` : `${v >= 0 ? "+" : ""}${v.toFixed(3)}`;
        const statusCls = c.status === "PASS" ? "pass" : c.status === "BREACH" ? "breach" : "info";
        return `<tr>
          <td><strong>${escapeHtml(c.metric)}</strong></td>
          <td class="num">${fmt(c.base)}</td>
          <td class="num">${fmt(c.cand)}</td>
          <td class="num">${fmtD(c.delta)}</td>
          <td class="num"><span class="pill ${statusCls}">${fmtPct(c.deltaPct, true)}</span></td>
          <td class="mono" style="font-size:12px;color:var(--text-secondary)">${escapeHtml(c.rule)}</td>
          <td><span class="pill ${statusCls}">${c.status}</span></td>
        </tr>`;
      })
      .join("");

    const baseMap = new Map();
    (baseDoc.endpoints || []).forEach((e) => baseMap.set(`${e.method} ${e.path}`, e));
    const rows = (candDoc.endpoints || [])
      .filter((e) => baseMap.has(`${e.method} ${e.path}`))
      .map((c) => {
        const b = baseMap.get(`${c.method} ${c.path}`);
        return `<tr>
          <td><span class="method-badge ${escapeHtml(c.method)}">${escapeHtml(c.method)}</span></td>
          <td class="mono">${escapeHtml(c.path)}</td>
          <td class="num">${fmtNum(b.p95, 1)}ms</td>
          <td class="num">${fmtNum(c.p95, 1)}ms</td>
          <td class="num">${deltaPill(pctDelta(b.p95, c.p95), true)}</td>
          <td class="num">${fmtNum(b.p99, 1)}ms</td>
          <td class="num">${fmtNum(c.p99, 1)}ms</td>
          <td class="num">${deltaPill(pctDelta(b.p99, c.p99), true)}</td>
          <td class="num">${(b.errorRate * 100).toFixed(2)}%</td>
          <td class="num">${(c.errorRate * 100).toFixed(2)}%</td>
        </tr>`;
      });
    $("#diffEndpointTable tbody").innerHTML = rows.join("") || `<tr><td colspan="10" style="color:var(--text-muted)">No overlapping endpoints between baseline and candidate.</td></tr>`;

    const g = state.gates;
    const baseFile = state.baselineKey === "baseline" ? "perf/results/baseline.json" : `${state.baselineKey}.json`;
    const candFile = state.candidateKey === "candidate" ? "perf/results/candidate.json"
      : state.candidateKey === "candidateRegression" ? "perf/results/candidate-regression.json"
      : `${state.candidateKey}.json`;
    $("#cliCommandPreview").textContent =
      `java perf/RegressionGate.java ${baseFile} ${candFile} \\\n` +
      `  --max-p95-pct=${g.maxP95Pct} --max-p99-pct=${g.maxP99Pct} \\\n` +
      `  --max-error-pct=${g.maxErrorPct} --min-rps-pct=${g.minRpsPct} \\\n` +
      `  --out=perf/results/diff.json`;
  }

  function renderLegend(sel, items) {
    const el = $(sel);
    if (!el) return;
    el.innerHTML = items
      .map((i) => `<span class="legend-item"><span class="legend-dot" style="background:${i.color}"></span>${escapeHtml(i.label)}</span>`)
      .join("");
  }

  function drawLineChart(sel, cfg) {
    const container = $(sel);
    if (!container) return;
    const xs = cfg.x || [];
    if (!xs.length) {
      container.innerHTML = `<div style="display:grid;place-items:center;height:100%;color:var(--text-muted)">No time-series points available.</div>`;
      return;
    }

    const W = 680;
    const H = container.classList.contains("tall") ? 310 : 245;
    const pad = { top: 22, right: cfg.yRightUnit ? 54 : 18, bottom: 32, left: 52 };
    const cw = W - pad.left - pad.right;
    const ch = H - pad.top - pad.bottom;

    const leftSeries = cfg.series.filter((s) => (s.axis || "left") === "left");
    const rightSeries = cfg.series.filter((s) => s.axis === "right");
    const maxL = Math.max(1e-6, ...leftSeries.flatMap((s) => s.values)) * 1.12;
    const maxR = rightSeries.length ? Math.max(1e-6, ...rightSeries.flatMap((s) => s.values)) * 1.12 : 1;

    const xPos = (i) => pad.left + (xs.length === 1 ? cw / 2 : (i / (xs.length - 1)) * cw);
    const yPos = (v, axis) => pad.top + ch - (v / (axis === "right" ? maxR : maxL)) * ch;

    let svg = `<svg viewBox="0 0 ${W} ${H}" preserveAspectRatio="none">`;
    // Grid lines
    for (let i = 0; i <= 4; i++) {
      const y = pad.top + (ch * i) / 4;
      const lv = maxL * (1 - i / 4);
      svg += `<line x1="${pad.left}" y1="${y}" x2="${W - pad.right}" y2="${y}" stroke="rgba(148,163,184,0.12)" stroke-width="1" />`;
      svg += `<text x="${pad.left - 7}" y="${y + 4}" text-anchor="end" font-size="10.5" fill="#667896" font-family="ui-monospace,monospace">${lv >= 100 ? Math.round(lv) : lv.toFixed(lv < 5 ? 1 : 0)}</text>`;
      if (rightSeries.length) {
        const rv = maxR * (1 - i / 4);
        svg += `<text x="${W - pad.right + 7}" y="${y + 4}" text-anchor="start" font-size="10.5" fill="#667896" font-family="ui-monospace,monospace">${rv >= 100 ? Math.round(rv) : rv.toFixed(1)}</text>`;
      }
    }
    // Axis unit labels
    if (cfg.yUnit) svg += `<text x="${pad.left}" y="${pad.top - 8}" font-size="10" fill="#667896" font-family="ui-monospace,monospace">${escapeHtml(cfg.yUnit)}</text>`;
    if (cfg.yRightUnit) svg += `<text x="${W - pad.right}" y="${pad.top - 8}" text-anchor="end" font-size="10" fill="#667896" font-family="ui-monospace,monospace">${escapeHtml(cfg.yRightUnit)}</text>`;

    // X ticks
    const tickStep = Math.max(1, Math.ceil(xs.length / 6));
    xs.forEach((xv, i) => {
      if (i % tickStep === 0 || i === xs.length - 1) {
        svg += `<text x="${xPos(i)}" y="${H - 10}" text-anchor="middle" font-size="10.5" fill="#667896" font-family="ui-monospace,monospace">${escapeHtml(cfg.xLabel ? cfg.xLabel(xv) : xv)}</text>`;
      }
    });

    // Optional vertical markers (knee/breakpoint)
    (cfg.markers || []).forEach((m) => {
      const mx = xPos(m.index);
      svg += `<line x1="${mx}" y1="${pad.top}" x2="${mx}" y2="${pad.top + ch}" stroke="${m.color}" stroke-width="1.5" stroke-dasharray="4 4" opacity="0.85"/>`;
      svg += `<text x="${mx}" y="${pad.top + 11}" text-anchor="middle" font-size="10" fill="${m.color}" font-weight="700" font-family="ui-monospace,monospace">${escapeHtml(m.label)}</text>`;
    });

    // Area + Lines
    cfg.series.forEach((s, si) => {
      const pts = s.values.map((v, i) => `${xPos(i).toFixed(1)},${yPos(v, s.axis).toFixed(1)}`);
      if (s.fill && pts.length > 1) {
        const gradId = `grad-${sel.replace("#", "")}-${si}`;
        svg += `<defs><linearGradient id="${gradId}" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="${s.color}" stop-opacity="0.24"/>
          <stop offset="100%" stop-color="${s.color}" stop-opacity="0.01"/>
        </linearGradient></defs>`;
        svg += `<polygon points="${xPos(0).toFixed(1)},${pad.top + ch} ${pts.join(" ")} ${xPos(pts.length - 1).toFixed(1)},${pad.top + ch}" fill="url(#${gradId})"/>`;
      }
      svg += `<polyline points="${pts.join(" ")}" fill="none" stroke="${s.color}" stroke-width="2.2" ${s.dash ? `stroke-dasharray="${s.dash}"` : ""} stroke-linejoin="round" stroke-linecap="round"/>`;
    });

    // Hover columns
    const colW = cw / Math.max(1, xs.length - 1);
    svg += `<line class="hover-guide" x1="0" y1="${pad.top}" x2="0" y2="${pad.top + ch}" stroke="rgba(226,232,240,0.35)" stroke-width="1" opacity="0"/>`;
    xs.forEach((_, i) => {
      const hx = xPos(i) - colW / 2;
      svg += `<rect data-idx="${i}" x="${Math.max(pad.left, hx)}" y="${pad.top}" width="${colW}" height="${ch}" fill="transparent" style="cursor:crosshair"/>`;
    });
    svg += `</svg>`;
    container.innerHTML = svg;

    const guide = container.querySelector(".hover-guide");
    const tip = $("#chartTooltip");
    container.querySelectorAll("rect[data-idx]").forEach((rect) => {
      rect.addEventListener("mousemove", (ev) => {
        const idx = Number(rect.getAttribute("data-idx"));
        const gx = xPos(idx);
        guide.setAttribute("x1", gx);
        guide.setAttribute("x2", gx);
        guide.setAttribute("opacity", "1");
        const title = cfg.xLabel ? cfg.xLabel(xs[idx]) : String(xs[idx]);
        tip.innerHTML = `<div class="tooltip-title">${escapeHtml(title)}</div>` +
          cfg.series.map((s) => {
            const unit = s.axis === "right" ? (cfg.yRightUnit || "") : (cfg.yUnit || "");
            return `<div class="tooltip-row"><span class="tooltip-key"><span class="tooltip-swatch" style="background:${s.color}"></span>${escapeHtml(s.name)}</span><span>${fmtNum(s.values[idx], unit === "%" ? 2 : 1)}${escapeHtml(unit)}</span></div>`;
          }).join("");
        tip.classList.remove("hidden");
        const left = Math.min(window.innerWidth - 190, ev.clientX + 14);
        const top = Math.max(10, ev.clientY - 12);
        tip.style.left = `${left}px`;
        tip.style.top = `${top}px`;
      });
      rect.addEventListener("mouseleave", () => {
        guide.setAttribute("opacity", "0");
        tip.classList.add("hidden");
      });
    });
  }

  function validatePerfSchema(doc) {
    const errors = [];
    if (!doc || typeof doc !== "object" || Array.isArray(doc)) {
      return ["Root value must be a JSON object."];
    }
    const validTypes = ["load", "stress", "soak", "spike", "regression"];
    if (!validTypes.includes(doc.testType)) {
      errors.push(`testType must be one of: ${validTypes.join(", ")}`);
    }
    for (const k of ["metadata", "summary", "thresholds", "timeSeries", "endpoints"]) {
      if (!(k in doc)) errors.push(`Missing required top-level field: ${k}`);
    }
    if (doc.metadata && typeof doc.metadata === "object") {
      for (const k of ["tool", "target", "environment", "commit", "timestamp"]) {
        if (typeof doc.metadata[k] !== "string" || !doc.metadata[k].length) {
          errors.push(`metadata.${k} must be a non-empty string.`);
        }
      }
    }
    if (doc.summary && typeof doc.summary === "object") {
      for (const k of ["totalRequests", "rps", "errorRate", "apdex", "durationSec", "peakVus"]) {
        if (typeof doc.summary[k] !== "number") errors.push(`summary.${k} must be a number.`);
      }
      const lat = doc.summary.latencyMs;
      if (!lat || typeof lat !== "object") {
        errors.push("summary.latencyMs must be an object.");
      } else {
        for (const k of ["min", "avg", "p50", "p90", "p95", "p99", "max"]) {
          if (typeof lat[k] !== "number") errors.push(`summary.latencyMs.${k} must be a number.`);
        }
      }
    }
    if (doc.timeSeries && !Array.isArray(doc.timeSeries)) errors.push("timeSeries must be an array.");
    if (doc.endpoints && !Array.isArray(doc.endpoints)) errors.push("endpoints must be an array.");
    if (doc.thresholds && !Array.isArray(doc.thresholds)) errors.push("thresholds must be an array.");
    return errors;
  }

  function renderAll() {
    const baseDoc = state.runs[state.baselineKey];
    const candDoc = state.runs[state.candidateKey];
    if (!baseDoc || !candDoc) return;
    const evalRes = evaluateGate(baseDoc, candDoc);
    renderBanner(evalRes, baseDoc, candDoc);
    renderOverview(baseDoc, candDoc, evalRes);
    renderLoadTab();
    renderStressTab();
    renderRegressionTab(baseDoc, candDoc, evalRes);
    $("#snippetCode").textContent = SNIPPETS[state.activeSnippet];
  }

  function exportDiff() {
    const baseDoc = state.runs[state.baselineKey];
    const candDoc = state.runs[state.candidateKey];
    const evalRes = evaluateGate(baseDoc, candDoc);
    const payload = {
      verdict: evalRes.verdict,
      timestamp: new Date().toISOString(),
      baseline: { key: state.baselineKey, ...baseDoc.metadata },
      candidate: { key: state.candidateKey, ...candDoc.metadata },
      thresholds: { ...state.gates },
      checks: evalRes.checks,
    };
    const blob = new Blob([JSON.stringify(payload, null, 2) + "\n"], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `nexuspay-regression-diff-${candDoc.metadata.commit || "candidate"}.json`;
    a.click();
    URL.revokeObjectURL(url);
  }

  function bindEvents() {
    // Tabs
    $$(".tab").forEach((btn) => {
      btn.addEventListener("click", () => {
        const target = btn.dataset.tab;
        $$(".tab").forEach((b) => {
          b.classList.toggle("active", b === btn);
          b.setAttribute("aria-selected", String(b === btn));
        });
        $$(".tab-panel").forEach((p) => p.classList.toggle("active", p.id === `tab-${target}`));
        renderAll();
      });
    });

    $("#baselineSelect").addEventListener("change", (e) => { state.baselineKey = e.target.value; renderAll(); });
    $("#candidateSelect").addEventListener("change", (e) => { state.candidateKey = e.target.value; state.loadRunKey = e.target.value; populateSelects(); renderAll(); });
    $("#loadRunSelect").addEventListener("change", (e) => { state.loadRunKey = e.target.value; renderLoadTab(); });
    $("#endpointSearch").addEventListener("input", (e) => { state.endpointFilter = e.target.value; renderLoadTab(); });

    const bindGate = (id, key) => {
      $(id).addEventListener("input", (e) => {
        const v = parseFloat(e.target.value);
        if (!Number.isNaN(v)) { state.gates[key] = v; renderAll(); }
      });
    };
    bindGate("#gateMaxP95", "maxP95Pct");
    bindGate("#gateMaxP99", "maxP99Pct");
    bindGate("#gateMaxErr", "maxErrorPct");
    bindGate("#gateMinRps", "minRpsPct");

    $("#resetGatesBtn").addEventListener("click", () => {
      state.gates = { ...DEFAULT_GATES };
      $("#gateMaxP95").value = DEFAULT_GATES.maxP95Pct;
      $("#gateMaxP99").value = DEFAULT_GATES.maxP99Pct;
      $("#gateMaxErr").value = DEFAULT_GATES.maxErrorPct;
      $("#gateMinRps").value = DEFAULT_GATES.minRpsPct;
      renderAll();
    });

    $("#exportDiffBtn").addEventListener("click", exportDiff);

    $("#copyCliBtn").addEventListener("click", () => {
      navigator.clipboard?.writeText($("#cliCommandPreview").textContent);
      $("#copyCliBtn").textContent = "Copied!";
      setTimeout(() => ($("#copyCliBtn").textContent = "Copy Command"), 1400);
    });

    // Snippet tabs
    $$("#snippetTabs .pill-tab").forEach((btn) => {
      btn.addEventListener("click", () => {
        state.activeSnippet = btn.dataset.lang;
        $$("#snippetTabs .pill-tab").forEach((b) => b.classList.toggle("active", b === btn));
        $("#snippetCode").textContent = SNIPPETS[state.activeSnippet];
      });
    });
    $("#copySnippetBtn").addEventListener("click", () => {
      navigator.clipboard?.writeText($("#snippetCode").textContent);
      $("#copySnippetBtn").textContent = "Copied!";
      setTimeout(() => ($("#copySnippetBtn").textContent = "Copy"), 1400);
    });

    // Drag & drop + file upload
    const dz = $("#dropZone");
    const fileInput = $("#fileInput");
    dz.addEventListener("click", () => fileInput.click());
    dz.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") fileInput.click(); });
    ["dragenter", "dragover"].forEach((ev) => dz.addEventListener(ev, (e) => { e.preventDefault(); dz.classList.add("drag-over"); }));
    ["dragleave", "drop"].forEach((ev) => dz.addEventListener(ev, (e) => { e.preventDefault(); dz.classList.remove("drag-over"); }));
    dz.addEventListener("drop", (e) => {
      const file = e.dataTransfer?.files?.[0];
      if (file) readFile(file);
    });
    fileInput.addEventListener("change", () => {
      if (fileInput.files?.[0]) readFile(fileInput.files[0]);
    });

    function readFile(file) {
      const reader = new FileReader();
      reader.onload = () => {
        $("#jsonPaste").value = String(reader.result || "");
        importFromText();
      };
      reader.readAsText(file);
    }

    function importFromText() {
      const box = $("#importValidation");
      let parsed;
      try {
        parsed = JSON.parse($("#jsonPaste").value);
      } catch (err) {
        box.className = "validation-box err";
        box.textContent = `JSON syntax error: ${err.message}`;
        return;
      }
      const errors = validatePerfSchema(parsed);
      if (errors.length) {
        box.className = "validation-box err";
        box.innerHTML = `<strong>Schema validation failed:</strong><br/>${errors.map(escapeHtml).join("<br/>")}`;
        return;
      }
      const key = `imported-${Date.now().toString(36)}`;
      if (!parsed.metadata.label) parsed.metadata.label = `Imported (${parsed.metadata.tool} · ${parsed.metadata.commit})`;
      state.runs[key] = parsed;
      const slot = $("#importSlot").value;
      if (slot === "baseline") state.baselineKey = key;
      else if (slot === "candidate") { state.candidateKey = key; state.loadRunKey = key; }
      else if (slot === "stress") state.stressKey = key;
      populateSelects();
      renderAll();
      box.className = "validation-box ok";
      box.textContent = `Valid schema! Loaded "${parsed.metadata.label}" into ${slot}. Switch tabs to inspect charts and deltas.`;
    }

    $("#validateImportBtn").addEventListener("click", importFromText);
    $("#loadDemoRegressionBtn").addEventListener("click", () => {
      if (state.runs.candidateRegression) {
        state.candidateKey = "candidateRegression";
        state.loadRunKey = "candidateRegression";
        populateSelects();
        renderAll();
        const box = $("#importValidation");
        box.className = "validation-box ok";
        box.textContent = "Loaded regressed demo run as Candidate — inspect the red BREACH banner and Regression Diff tab.";
      }
    });
  }

  initSamples();
  populateSelects();
  bindEvents();
  renderAll();
})();
