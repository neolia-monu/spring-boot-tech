# Java 21 Virtual Threads Load Benchmark

This benchmark quantifies the real-world impact of enabling **`spring.threads.virtual.enabled: true`** across NexusPay's Spring Boot 4.2.1 microservices (configured globally in [`config-repo/application.yml`](../../config-repo/application.yml)). It compares a fixed platform thread pool against Java 21 Virtual Threads (`Executors.newVirtualThreadPerTaskExecutor()`) across both pure I/O fan-out and HikariCP-bounded database contention.

## 1. Benchmark Environment & Methodology

- **Harness**: [`perf/VirtualThreadsBench.java`](../../perf/VirtualThreadsBench.java) (zero-dependency single-file Java 21 program)
- **Live HTTP/Load script**: [`perf/k6/ledger-and-query-benchmark.js`](../../perf/k6/ledger-and-query-benchmark.js)
- **Runners**: [`perf/run-benchmark.sh`](../../perf/run-benchmark.sh) (Linux/macOS) and [`perf/run-benchmark.ps1`](../../perf/run-benchmark.ps1) (Windows)
- **Hardware / Runtime (Measured Run)**:
  - **JDK**: `21.0.12.1` (Eclipse Adoptium, OpenJDK 64-Bit Server VM)
  - **OS**: `Windows 11 10.0 (amd64)`
  - **CPU cores**: `28` (fixed platform pool size = `min(64, max(16, cores * 2))` = `56`)
  - **Timing**: End-to-end latency measured from a shared `CountDownLatch` release timestamp (`releaseTime`) so thread-pool queue wait time is faithfully included for **both** executors.
  - **DB pool simulation**: Non-fair `Semaphore(N, false)` mirroring HikariCP's `ConcurrentBag` handoff behavior under contention.

```bash
# Re-run the zero-dependency Java 21 benchmark
java perf/VirtualThreadsBench.java

# Optionally execute the k6 load test against a running stack
RUN_K6=true BASE_URL=http://localhost:8080 JWT_TOKEN=<jwt> ./perf/run-benchmark.sh
```

## 2. Measured Results (Actual Run Output)

| Scenario | Executor | Wall s | RPS | p50 ms | p95 ms | p99 ms | Peak Platform Thr Δ | Heap Δ MB |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Pure I/O fan-out (25ms HTTP/gRPC, n=1000) | `Platform(56)` | 0.46 | 2,153.2 | 231.9 | 437.9 | 461.3 | 56 | 0.00 |
| Pure I/O fan-out (25ms HTTP/gRPC, n=1000) | `VirtualThreads` | **0.03** | **30,989.6** | **31.0** | **32.2** | **32.2** | **14** | 2.00 |
| HikariCP-10 contention (20ms I/O + 5ms DB, n=600) | `Platform(56)` | **0.38** | **1,580.4** | **202.7** | **361.4** | **375.4** | 56 | 0.00 |
| HikariCP-10 contention (20ms I/O + 5ms DB, n=600) | `VirtualThreads` | 0.68 | 878.0 | 332.6 | 636.4 | 683.3 | 0 | 0.00 |
| HikariCP-20 contention (20ms I/O + 5ms DB, n=600) | `Platform(56)` | **0.31** | **1,961.0** | **167.1** | **292.3** | **298.9** | 56 | 0.00 |
| HikariCP-20 contention (20ms I/O + 5ms DB, n=600) | `VirtualThreads` | 0.43 | 1,401.2 | 214.3 | 407.5 | 428.1 | 0 | 0.00 |
| High concurrency I/O (50ms HTTP/gRPC, n=2000) | `Platform(56)` | 2.14 | 934.9 | 1,053.8 | 2,014.9 | 2,138.2 | 56 | 0.00 |
| High concurrency I/O (50ms HTTP/gRPC, n=2000) | `VirtualThreads` | **0.05** | **36,701.4** | **53.2** | **54.4** | **54.5** | **0** | 2.00 |

### Relative Comparison (Virtual Threads vs Fixed Platform Pool)

| Scenario | Throughput Ratio | p99 Latency Δ | Winner |
| :--- | ---: | ---: | :--- |
| Pure I/O fan-out (25ms HTTP/gRPC) | **14.39x** (30,989.6 vs 2,153.2 RPS) | **-93.0%** (32.2ms vs 461.3ms) | Virtual Threads |
| High concurrency I/O (50ms HTTP/gRPC) | **39.26x** (36,701.4 vs 934.9 RPS) | **-97.5%** (54.5ms vs 2,138.2ms) | Virtual Threads |
| HikariCP-10 contention (20ms I/O + 5ms DB) | 0.56x (878.0 vs 1,580.4 RPS) | +82.0% (683.3ms vs 375.4ms) | Platform Pool (natural backpressure) |
| HikariCP-20 contention (20ms I/O + 5ms DB) | 0.71x (1,401.2 vs 1,961.0 RPS) | +43.2% (428.1ms vs 298.9ms) | Platform Pool (natural backpressure) |

> **Note on `Peak Platform Thr Δ`**: `ThreadMXBean.getPeakThreadCount()` counts *OS/carrier platform threads*, not virtual threads. After the warmup phase populated the carrier `ForkJoinPool`, pure virtual-thread workloads added **0–14** OS threads compared to **56** dedicated worker threads for the platform pool. `Heap Δ MB` reflects a single GC-to-GC snapshot (`~2 MB` for 1,000–2,000 live virtual thread stacks and futures).

## 3. HikariCP Contention & Backpressure Takeaways for NexusPay

1. **Massive wins for I/O-bound microservices**: Services making outbound HTTP, gRPC, Redis, LDAP, or Kafka waits (`api-gateway`, `graphql-gateway`, `account-query-service`, `fraud-scoring-service`) gain **14x–39x throughput** and **>93% lower p99 latency** with virtual threads because parked requests release their carrier thread immediately.
2. **Virtual threads do NOT eliminate downstream resource bottlenecks**: Under the **HikariCP-10** and **HikariCP-20** scenarios, all 600 virtual threads finish the 20ms upstream I/O concurrently and immediately slam the bounded DB pool at once. Without concurrency shedding, the thundering-herd wakeup overhead degrades throughput (`0.56x` at pool size 10, narrowing to `0.71x` at pool size 20) compared to a 56-thread pool whose queue naturally throttles concurrent arrivals.
3. **Production guidance applied in NexusPay**:
   - **Never remove HikariCP limits or bulkheads** just because virtual threads are enabled.
   - Pair virtual threads with **Resilience4j `@Bulkhead`** (e.g., `max-concurrent-calls: 10` on `ledgerAuthoritative` in `config-repo/account-query-service.yml`) and **Spring Boot 4 native `@ConcurrencyLimit`**.
   - Avoid `synchronized` blocks holding I/O or JDBC connections (Java 21 thread pinning); prefer `ReentrantLock` or non-blocking pools (note: pinning is further relaxed in JDK 24 via JEP 491).
   - Size `spring.datasource.hikari.maximum-pool-size` from PostgreSQL CPU/I/O saturation and replica count rather than HTTP request concurrency.

## 4. Caveats

- This benchmark uses synthetic sleep delays (`TimeUnit.MILLISECONDS.sleep`) on Windows 11 where OS scheduler timer granularity can amplify small wakeups under heavy `Semaphore` contention. Re-run on Linux containers alongside `k6` (`perf/k6/ledger-and-query-benchmark.js`) against real PostgreSQL/Redis/Kafka instances before tuning production HikariCP limits.
- Numbers will vary with CPU count, OS scheduler, heap sizing, and GC choice.
