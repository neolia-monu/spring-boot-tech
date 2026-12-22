(() => {
    "use strict";

    const API_BASE = "/internal/api/v1/status";
    const TIER_ORDER = ["Edge", "Core Domain", "AI & Orchestration", "Platform Infra"];

    const state = {
        services: [],
        summary: null,
        incidents: [],
        tierFilter: "",
        statusFilter: "",
        searchQuery: "",
        refreshTimer: null,
        refreshMs: 10000
    };

    const el = {
        banner: document.getElementById("platformBanner"),
        bannerTitle: document.getElementById("bannerTitle"),
        bannerSubtitle: document.getElementById("bannerSubtitle"),
        lastPolledValue: document.getElementById("lastPolledValue"),
        pollCycleValue: document.getElementById("pollCycleValue"),
        kpiTotal: document.getElementById("kpiTotal"),
        kpiTiersSub: document.getElementById("kpiTiersSub"),
        kpiUp: document.getElementById("kpiUp"),
        kpiDegraded: document.getElementById("kpiDegraded"),
        kpiDown: document.getElementById("kpiDown"),
        kpiUptime: document.getElementById("kpiUptime"),
        kpiAvgLatency: document.getElementById("kpiAvgLatency"),
        searchInput: document.getElementById("searchInput"),
        tierFilter: document.getElementById("tierFilter"),
        statusPills: document.querySelectorAll(".pill[data-status]"),
        tiersContainer: document.getElementById("tiersContainer"),
        incidentsList: document.getElementById("incidentsList"),
        incidentCountBadge: document.getElementById("incidentCountBadge"),
        pollNowBtn: document.getElementById("pollNowBtn"),
        pollNowLabel: document.getElementById("pollNowLabel"),
        refreshSelect: document.getElementById("refreshIntervalSelect"),
        modal: document.getElementById("detailModal"),
        modalTitle: document.getElementById("modalTitle"),
        modalSubtitle: document.getElementById("modalSubtitle"),
        modalStatusPill: document.getElementById("modalStatusPill"),
        modalBody: document.getElementById("modalBody"),
        modalCloseBtn: document.getElementById("modalCloseBtn")
    };

    function escapeHtml(raw) {
        return String(raw == null ? "" : raw)
            .replaceAll("&", "&amp;")
            .replaceAll("<", "&lt;")
            .replaceAll(">", "&gt;")
            .replaceAll('"', "&quot;")
            .replaceAll("'", "&#39;");
    }

    function formatTime(iso) {
        if (!iso) return "—";
        const date = new Date(iso);
        if (Number.isNaN(date.getTime())) return iso;
        return date.toLocaleTimeString([], { hour12: false, hour: "2-digit", minute: "2-digit", second: "2-digit" });
    }

    function formatDuration(seconds) {
        if (seconds == null) return "";
        if (seconds < 60) return `${seconds}s`;
        const m = Math.floor(seconds / 60);
        const s = seconds % 60;
        if (m < 60) return `${m}m ${s}s`;
        const h = Math.floor(m / 60);
        return `${h}h ${m % 60}m`;
    }

    function bannerCopy(status) {
        switch (status) {
            case "OPERATIONAL":
                return ["All Systems Operational", "Every monitored NexusPay service is responding healthy."];
            case "DEGRADED":
                return ["Degraded Performance", "One or more services report OUT_OF_SERVICE, WARN, or awaiting initial probe."];
            case "PARTIAL_OUTAGE":
                return ["Partial Platform Outage", "One or more services are currently DOWN. Investigate active incidents below."];
            case "MAJOR_OUTAGE":
                return ["Major Platform Outage", "Half or more of monitored services are unreachable or returning HTTP 5xx."];
            default:
                return ["Status Unknown", "Awaiting health probe telemetry."];
        }
    }

    async function fetchJson(url, options = {}) {
        const response = await fetch(url, {
            credentials: "same-origin",
            headers: { Accept: "application/json", ...(options.headers || {}) },
            ...options
        });
        if (!response.ok) {
            throw new Error(`HTTP ${response.status} on ${url}`);
        }
        return response.json();
    }

    async function loadAll() {
        try {
            const [summary, services, incidents] = await Promise.all([
                fetchJson(`${API_BASE}/summary`),
                fetchJson(`${API_BASE}/services`),
                fetchJson(`${API_BASE}/incidents?limit=100`)
            ]);
            state.summary = summary;
            state.services = services;
            state.incidents = incidents;
            populateTierOptions(summary.tiers || []);
            renderSummary();
            renderServices();
            renderIncidents();
        } catch (err) {
            el.banner.className = "platform-banner status-major_outage";
            el.bannerTitle.textContent = "Unable to Reach Monitor API";
            el.bannerSubtitle.textContent = err.message;
        }
    }

    function populateTierOptions(tiers) {
        const existing = el.tierFilter.value;
        const ordered = [...new Set([...TIER_ORDER.filter(t => tiers.includes(t)), ...tiers])];
        el.tierFilter.innerHTML = `<option value="">All Tiers</option>` +
            ordered.map(t => `<option value="${escapeHtml(t)}">${escapeHtml(t)}</option>`).join("");
        if (ordered.includes(existing)) {
            el.tierFilter.value = existing;
        }
    }

    function renderSummary() {
        const s = state.summary;
        if (!s) return;

        const [title, subtitle] = bannerCopy(s.overallStatus);
        el.banner.className = `platform-banner status-${String(s.overallStatus).toLowerCase()}`;
        el.bannerTitle.textContent = title;
        el.bannerSubtitle.textContent = subtitle;
        el.lastPolledValue.textContent = formatTime(s.lastPolledAt);
        el.pollCycleValue.textContent = `${s.pollIntervalSeconds || 15}s`;

        el.kpiTotal.textContent = s.totalServices;
        el.kpiTiersSub.textContent = `${(s.tiers || []).length} architectural tiers`;
        el.kpiUp.textContent = s.upCount;
        el.kpiDegraded.textContent = s.degradedCount;
        el.kpiDown.textContent = s.downCount;
        el.kpiUptime.textContent = `${Number(s.uptimePercent || 0).toFixed(2)}%`;
        el.kpiAvgLatency.textContent = `Avg latency: ${Number(s.avgLatencyMs || 0).toFixed(1)}ms`;
    }

    function getFilteredServices() {
        const q = state.searchQuery.trim().toLowerCase();
        return state.services.filter(svc => {
            if (state.tierFilter && svc.tier !== state.tierFilter) return false;
            if (state.statusFilter && svc.status !== state.statusFilter) return false;
            if (q) {
                const hay = `${svc.id} ${svc.name} ${svc.tier} ${svc.description || ""}`.toLowerCase();
                if (!hay.includes(q)) return false;
            }
            return true;
        });
    }

    function buildHeartbeatHtml(history) {
        const ticks = Array.isArray(history) ? history.slice(-60) : [];
        const padCount = Math.max(0, 60 - ticks.length);
        const cells = [];
        for (let i = 0; i < padCount; i++) {
            cells.push(`<span class="tick" title="No sample yet"></span>`);
        }
        for (const t of ticks) {
            const title = `${t.status} · ${t.latencyMs}ms · HTTP ${t.httpStatus} · ${formatTime(t.checkedAt)} ${t.message ? "· " + t.message : ""}`;
            cells.push(`<span class="tick ${escapeHtml(t.status)}" title="${escapeHtml(title)}"></span>`);
        }
        return cells.join("");
    }

    function renderServices() {
        const filtered = getFilteredServices();
        if (filtered.length === 0) {
            el.tiersContainer.innerHTML = `<div class="empty-state">No services match the active filters.</div>`;
            return;
        }

        const groups = new Map();
        for (const svc of filtered) {
            if (!groups.has(svc.tier)) groups.set(svc.tier, []);
            groups.get(svc.tier).push(svc);
        }

        const tierNames = [...groups.keys()].sort((a, b) => {
            const ia = TIER_ORDER.indexOf(a);
            const ib = TIER_ORDER.indexOf(b);
            return (ia === -1 ? 99 : ia) - (ib === -1 ? 99 : ib);
        });

        el.tiersContainer.innerHTML = tierNames.map(tier => {
            const list = groups.get(tier);
            const upCount = list.filter(s => s.status === "UP").length;
            const cardsHtml = list.map(svc => {
                const borderClass = svc.status === "DOWN" ? "border-down" : (svc.status === "DEGRADED" ? "border-degraded" : "");
                const comps = (svc.components || []).slice(0, 6).map(c =>
                    `<span class="comp-chip"><span class="comp-dot ${escapeHtml(c.status)}"></span>${escapeHtml(c.name)}</span>`
                ).join("");
                const failPill = svc.consecutiveFailures > 0
                    ? `<span class="fail-pill mono">${svc.consecutiveFailures} fail${svc.consecutiveFailures > 1 ? "s" : ""}</span>`
                    : "";
                return `
                    <article class="service-card ${borderClass}" data-service-id="${escapeHtml(svc.id)}" tabindex="0" role="button">
                        <div class="card-top">
                            <div>
                                <div class="service-name">${escapeHtml(svc.name)}</div>
                                <div class="service-id mono">${escapeHtml(svc.id)} &bull; ${escapeHtml(svc.url.replace(/^https?:\/\//, "").replace(/\/actuator\/health$/, ""))}</div>
                            </div>
                            <span class="status-badge ${escapeHtml(svc.status)}">${escapeHtml(svc.status)}</span>
                        </div>
                        <div class="heartbeat-wrap">
                            <div class="heartbeat-bar">${buildHeartbeatHtml(svc.history)}</div>
                            <div class="heartbeat-caption mono">
                                <span>60 checks ago</span>
                                <span>${Number(svc.uptimePercent || 0).toFixed(2)}% uptime</span>
                                <span>Now</span>
                            </div>
                        </div>
                        <div class="metrics-row mono">
                            <div class="latency-group">
                                <span>Last <strong>${svc.lastLatencyMs}ms</strong></span>
                                <span>Avg ${Number(svc.avgLatencyMs || 0).toFixed(1)}ms</span>
                                <span>p95 ${svc.p95LatencyMs}ms</span>
                            </div>
                            ${failPill}
                        </div>
                        ${comps ? `<div class="chips-row">${comps}</div>` : `<div class="service-id">${escapeHtml(svc.lastMessage || "")}</div>`}
                    </article>
                `;
            }).join("");

            return `
                <section>
                    <div class="tier-section-header">
                        <h2 class="tier-title">${escapeHtml(tier)}</h2>
                        <span class="tier-counts mono">${upCount}/${list.length} UP</span>
                    </div>
                    <div class="services-grid">${cardsHtml}</div>
                </section>
            `;
        }).join("");

        el.tiersContainer.querySelectorAll(".service-card").forEach(card => {
            card.addEventListener("click", () => openServiceModal(card.dataset.serviceId));
            card.addEventListener("keydown", e => {
                if (e.key === "Enter" || e.key === " ") {
                    e.preventDefault();
                    openServiceModal(card.dataset.serviceId);
                }
            });
        });
    }

    function renderIncidents() {
        const list = state.incidents || [];
        el.incidentCountBadge.textContent = `${list.length} event${list.length === 1 ? "" : "s"}`;
        if (list.length === 0) {
            el.incidentsList.innerHTML = `<div class="empty-state subtle">No state transitions recorded yet.</div>`;
            return;
        }
        el.incidentsList.innerHTML = list.map(inc => {
            const dur = inc.durationSeconds != null ? ` &bull; lasted ${formatDuration(inc.durationSeconds)}` : "";
            return `
                <div class="incident-row">
                    <span class="sev-badge ${escapeHtml(inc.severity)}">${escapeHtml(inc.severity)}</span>
                    <div>
                        <div><strong>${escapeHtml(inc.serviceName)}</strong> <span class="mono">${escapeHtml(inc.previousStatus)} &rarr; ${escapeHtml(inc.newStatus)}</span></div>
                        <div class="incident-meta">${escapeHtml(inc.tier)} &bull; ${escapeHtml(inc.message || "State transition")}${dur}</div>
                    </div>
                    <div class="incident-time mono">${formatTime(inc.timestamp)}</div>
                </div>
            `;
        }).join("");
    }

    async function openServiceModal(serviceId) {
        try {
            const svc = await fetchJson(`${API_BASE}/services/${encodeURIComponent(serviceId)}`);
            el.modalTitle.textContent = svc.name;
            el.modalSubtitle.textContent = `${svc.id} · ${svc.tier} · ${svc.url}`;
            el.modalStatusPill.textContent = svc.status;
            el.modalStatusPill.className = `status-badge ${svc.status}`;

            const compRows = (svc.components || []).length > 0
                ? `<table class="component-table">
                    <thead><tr><th>Component</th><th>Status</th><th>Details</th></tr></thead>
                    <tbody>${svc.components.map(c => `
                        <tr>
                            <td class="mono">${escapeHtml(c.name)}</td>
                            <td><span class="status-badge ${escapeHtml(c.status)}">${escapeHtml(c.status)}</span></td>
                            <td class="mono">${escapeHtml(JSON.stringify(c.details || {}))}</td>
                        </tr>`).join("")}
                    </tbody>
                   </table>`
                : `<p class="incident-meta">No Actuator sub-components reported on the latest probe.</p>`;

            el.modalBody.innerHTML = `
                <p>${escapeHtml(svc.description || "Monitored NexusPay microservice")}</p>
                <div class="detail-grid mono">
                    <div class="detail-box"><span>Last Latency</span><strong>${svc.lastLatencyMs}ms</strong></div>
                    <div class="detail-box"><span>Avg / p95</span><strong>${Number(svc.avgLatencyMs || 0).toFixed(1)} / ${svc.p95LatencyMs}ms</strong></div>
                    <div class="detail-box"><span>Uptime</span><strong>${Number(svc.uptimePercent || 0).toFixed(2)}%</strong></div>
                    <div class="detail-box"><span>HTTP Code</span><strong>${svc.httpStatus || "—"}</strong></div>
                </div>
                <div>
                    <div class="heartbeat-caption mono" style="margin-bottom:4px;">
                        <span>Heartbeat History (${(svc.history || []).length}/60 ticks)</span>
                        <span>Last msg: ${escapeHtml(svc.lastMessage || "—")}</span>
                    </div>
                    <div class="heartbeat-bar">${buildHeartbeatHtml(svc.history)}</div>
                </div>
                <div>
                    <h4 style="margin-bottom:6px;font-size:0.82rem;">Actuator Sub-Components</h4>
                    ${compRows}
                </div>
            `;
            el.modal.classList.remove("hidden");
        } catch (err) {
            console.error(err);
        }
    }

    function closeModal() {
        el.modal.classList.add("hidden");
    }

    function scheduleAutoRefresh() {
        if (state.refreshTimer) {
            clearInterval(state.refreshTimer);
            state.refreshTimer = null;
        }
        if (state.refreshMs > 0) {
            state.refreshTimer = setInterval(loadAll, state.refreshMs);
        }
    }

    el.pollNowBtn.addEventListener("click", async () => {
        el.pollNowBtn.disabled = true;
        el.pollNowLabel.textContent = "Polling...";
        try {
            await fetchJson(`${API_BASE}/poll`, { method: "POST" });
            await loadAll();
        } finally {
            el.pollNowBtn.disabled = false;
            el.pollNowLabel.textContent = "Poll Now";
        }
    });

    el.refreshSelect.addEventListener("change", () => {
        state.refreshMs = Number(el.refreshSelect.value);
        scheduleAutoRefresh();
    });

    el.searchInput.addEventListener("input", () => {
        state.searchQuery = el.searchInput.value;
        renderServices();
    });

    el.tierFilter.addEventListener("change", () => {
        state.tierFilter = el.tierFilter.value;
        renderServices();
    });

    el.statusPills.forEach(btn => {
        btn.addEventListener("click", () => {
            el.statusPills.forEach(p => p.classList.remove("active"));
            btn.classList.add("active");
            state.statusFilter = btn.dataset.status;
            renderServices();
        });
    });

    el.modalCloseBtn.addEventListener("click", closeModal);
    el.modal.addEventListener("click", e => {
        if (e.target === el.modal) closeModal();
    });
    document.addEventListener("keydown", e => {
        if (e.key === "Escape") closeModal();
    });

    loadAll();
    scheduleAutoRefresh();
})();
