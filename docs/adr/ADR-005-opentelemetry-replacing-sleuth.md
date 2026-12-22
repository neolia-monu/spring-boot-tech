# ADR-005: OpenTelemetry & Micrometer Tracing Replacing Spring Cloud Sleuth

- **Status**: Accepted
- **Date**: 2026-12-22

## Context
Spring Cloud Sleuth was retired in favor of Micrometer Observation and OpenTelemetry. Modern stacks require vendor-neutral trace propagation across HTTP and messaging boundaries.

## Decision
- Use `spring-boot-starter-opentelemetry`, `spring-boot-starter-zipkin`, and `io.micrometer:micrometer-registry-prometheus` across services.
- Propagate **W3C Trace Context** (`traceparent`, `tracestate`) by default while documenting **B3** header constants in `common-lib` for legacy Sleuth interoperability.
- Route telemetry through the local **OpenTelemetry Collector** to **Jaeger** (with Zipkin compatibility) and scrape metrics with **Prometheus** for **Grafana** dashboards.

## Consequences
- Positive: Standards-based observability with zero vendor lock-in across HTTP and Kafka.
- Negative: Requires running collector + backend containers for full visual tracing locally.
