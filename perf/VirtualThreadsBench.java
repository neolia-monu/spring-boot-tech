import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Zero-dependency Java 21 single-file benchmark comparing a fixed platform thread pool
 * against Java 21 Virtual Threads across simulated I/O latency and HikariCP-bounded
 * database connection pool contention.
 *
 * Run directly with:
 *   java perf/VirtualThreadsBench.java
 */
public class VirtualThreadsBench {

    private record Scenario(
            String name,
            int totalRequests,
            int ioLatencyMs,
            int dbPoolSize,
            int dbQueryMs,
            int platformPoolSize
    ) {}

    private record Result(
            String scenario,
            String executor,
            int requests,
            double wallSeconds,
            double throughputRps,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            int peakLiveThreads,
            double heapDeltaMb
    ) {}

    public static void main(String[] args) throws Exception {
        int platformThreads = Math.max(16, Math.min(64, Runtime.getRuntime().availableProcessors() * 2));

        System.out.println("=== NexusPay Java 21 Virtual Threads vs Platform Pool Benchmark ===");
        System.out.printf(Locale.ROOT, "JDK: %s (%s)%n",
                System.getProperty("java.version"), System.getProperty("java.vendor"));
        System.out.printf(Locale.ROOT, "OS: %s %s (%s) | CPU cores: %d | Fixed platform pool: %d%n%n",
                System.getProperty("os.name"), System.getProperty("os.version"),
                System.getProperty("os.arch"), Runtime.getRuntime().availableProcessors(),
                platformThreads);

        List<Scenario> scenarios = List.of(
                new Scenario("Pure I/O fan-out (25ms HTTP/gRPC)", 1000, 25, 0, 0, platformThreads),
                new Scenario("HikariCP-10 contention (20ms I/O + 5ms DB)", 600, 20, 10, 5, platformThreads),
                new Scenario("HikariCP-20 contention (20ms I/O + 5ms DB)", 600, 20, 20, 5, platformThreads),
                new Scenario("High concurrency I/O (50ms HTTP/gRPC)", 2000, 50, 0, 0, platformThreads)
        );

        // Warm-up both executor types
        runWorkload(new Scenario("warmup", 100, 5, 10, 2, platformThreads), true);
        runWorkload(new Scenario("warmup", 100, 5, 10, 2, platformThreads), false);

        List<Result> results = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            results.add(runWorkload(scenario, false));
            results.add(runWorkload(scenario, true));
        }

        System.out.printf(Locale.ROOT,
                "| %-44s | %-15s | %6s | %9s | %7s | %7s | %7s | %8s | %9s |%n",
                "Scenario", "Executor", "Wall s", "RPS", "p50 ms", "p95 ms", "p99 ms", "Peak Thr", "Heap dMB");
        System.out.println("|" + "-".repeat(46) + "|" + "-".repeat(17) + "|" + "-".repeat(8)
                + "|" + "-".repeat(11) + "|" + "-".repeat(9) + "|" + "-".repeat(9) + "|"
                + "-".repeat(9) + "|" + "-".repeat(10) + "|" + "-".repeat(11) + "|");

        for (Result r : results) {
            System.out.printf(Locale.ROOT,
                    "| %-44s | %-15s | %6.2f | %9.1f | %7.1f | %7.1f | %7.1f | %8d | %9.2f |%n",
                    r.scenario(), r.executor(), r.wallSeconds(), r.throughputRps(),
                    r.p50Ms(), r.p95Ms(), r.p99Ms(), r.peakLiveThreads(), r.heapDeltaMb());
        }

        System.out.println("\nSummary (Virtual Threads vs Platform Pool):");
        for (int i = 0; i < results.size(); i += 2) {
            Result plat = results.get(i);
            Result virt = results.get(i + 1);
            double speedup = virt.throughputRps() / plat.throughputRps();
            double p99Change = ((virt.p99Ms() - plat.p99Ms()) / plat.p99Ms()) * 100.0;
            System.out.printf(Locale.ROOT,
                    "  - %s: %.2fx throughput (%.1f vs %.1f RPS), p99 %+.1f%% (%.1fms vs %.1fms)%n",
                    plat.scenario(), speedup, virt.throughputRps(), plat.throughputRps(),
                    p99Change, virt.p99Ms(), plat.p99Ms());
        }
    }

    private static Result runWorkload(Scenario s, boolean virtualThreads) throws Exception {
        System.gc();
        Thread.sleep(50);

        MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
        ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
        threadBean.resetPeakThreadCount();

        long baselineThreads = threadBean.getThreadCount();
        long heapBefore = memoryBean.getHeapMemoryUsage().getUsed();

        ExecutorService executor = virtualThreads
                ? Executors.newVirtualThreadPerTaskExecutor()
                : Executors.newFixedThreadPool(s.platformPoolSize());

        long[] latenciesNs = new long[s.totalRequests()];
        java.util.concurrent.atomic.AtomicLong releaseTime = new java.util.concurrent.atomic.AtomicLong();
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<Void>> futures = new ArrayList<>(s.totalRequests());

        // Use a non-fair Semaphore to mirror HikariCP's ConcurrentBag handoff semantics under contention.
        Semaphore pool = s.dbPoolSize() > 0 ? new Semaphore(s.dbPoolSize(), false) : null;

        long wallStart = System.nanoTime();
        try (executor) {
            for (int i = 0; i < s.totalRequests(); i++) {
                final int idx = i;
                Callable<Void> task = () -> {
                    startGate.await();
                    if (s.ioLatencyMs() > 0) {
                        TimeUnit.MILLISECONDS.sleep(s.ioLatencyMs());
                    }
                    if (pool != null) {
                        pool.acquire();
                        try {
                            TimeUnit.MILLISECONDS.sleep(s.dbQueryMs());
                        } finally {
                            pool.release();
                        }
                    }
                    latenciesNs[idx] = System.nanoTime() - releaseTime.get();
                    return null;
                };
                futures.add(executor.submit(task));
            }
            // Capture release timestamp BEFORE opening the gate so pool-queue wait time
            // is faithfully included in end-to-end latency for BOTH executors.
            releaseTime.set(System.nanoTime());
            wallStart = releaseTime.get();
            startGate.countDown();
            for (Future<Void> f : futures) {
                f.get();
            }
        }
        long wallNs = System.nanoTime() - wallStart;

        int peakDelta = (int) Math.max(0, threadBean.getPeakThreadCount() - baselineThreads);
        long heapAfter = memoryBean.getHeapMemoryUsage().getUsed();
        double heapDeltaMb = (heapAfter - heapBefore) / (1024.0 * 1024.0);

        Arrays.sort(latenciesNs);
        double wallSec = wallNs / 1_000_000_000.0;
        double rps = s.totalRequests() / wallSec;

        return new Result(
                s.name(),
                virtualThreads ? "VirtualThreads" : "Platform(" + s.platformPoolSize() + ")",
                s.totalRequests(),
                wallSec,
                rps,
                percentileMs(latenciesNs, 50),
                percentileMs(latenciesNs, 95),
                percentileMs(latenciesNs, 99),
                peakDelta,
                heapDeltaMb
        );
    }

    private static double percentileMs(long[] sortedNs, double percentile) {
        int index = (int) Math.ceil((percentile / 100.0) * sortedNs.length) - 1;
        index = Math.max(0, Math.min(sortedNs.length - 1, index));
        return sortedNs[index] / 1_000_000.0;
    }
}
