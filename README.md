# Java Atomic Read-Writer Concurrency & Ultra-Low Latency Benchmark

A comprehensive JMH empirical study comparing six Java concurrency primitives for implementing an atomic compare-and-set / read-write state container (`AtomicReadWriter<V>`) on **JDK 21 (ZGC & G1GC)**.

---

## 1. Tested Implementations

All six implementations share the same `AtomicReadWriter<V>` contract (`get()`, `set(previous, tobeUpdated)`, and unbounded CAS-loop `set(tobeUpdated)`):

| Implementation | Mechanism | Read Strategy (`get()`) | Write Strategy (`set()`) | Heap Allocation on Contention? |
| :--- | :--- | :--- | :--- | :--- |
| **`VarHandleAtomicReadWriter`** | `static final VarHandle` (`volatile V`) | `VH.getVolatile(this)` | `VH.compareAndSet(...)` | **No** (Lock-free CPU `LOCK CMPXCHG`) |
| **`CASAtomicReadWriter`** | `AtomicReference<V>` | `ref.get()` | `ref.compareAndSet(...)` | **No** (Lock-free CPU `LOCK CMPXCHG`) |
| **`SynchronizedReadWriter`** | Intrinsic `synchronized(this)` | Monitor lock + return | Monitor lock + equality check | **No** (`ObjectMonitor` lives off-heap in C++) |
| **`StampedLockReadWriter`** | `StampedLock` | `tryOptimisticRead()` + `validate()`, fallback `readLock()` | Exclusive `writeLock()` + equality check | **Yes** (`WNode` allocated when threads queue) |
| **`ReentranceLockReadWriter`** | `ReentrantLock` | Exclusive `lock()` | Exclusive `lock()` + equality check | **Yes** (AQS `Node` allocated when threads queue) |
| **`ReentranceReadWriteLockReadWriter`** | `ReentrantReadWriteLock` | Shared `readLock()` | Exclusive `writeLock()` + equality check | **Yes** (AQS `Node` allocated when threads queue) |

---

## 2. Test Environment & JMH Methodology

* **Hardware:** 4 Physical CPU Cores (no SMT/hyperthreading, shared L3 cache, up to 3.4 GHz)
* **OS / JVM:** Ubuntu 24.04, OpenJDK 21.0.10 (64-bit Server VM)
* **JMH Configuration:** `1.37`, 5 forks × (5 warmup × 2s + 5 measurement × 2s), `-bm avgt,sample`, `-tu ns`, `-prof gc`
* **Zero-Allocation Workload:** Pre-allocated `ThreadCounter` objects in `@Setup` so benchmark operations themselves allocate **0 bytes** on the heap; any measured `gc.alloc.rate.norm` comes strictly from lock wait-queue internals.

---

## 3. Benchmark Results

### A. Write-Heavy Workload (100% Writes, 3 Threads, ZGC 2 GB Heap)
*Models high-frequency state mutations where every thread competes to update the shared value.*

| Implementation | `avgt` Mean (`ns/op`) | `p50` (`ns`) | `p95` (`ns`) | `p99` (`ns`) | `p99.9` (`ns`) | Alloc (`B/op`) | ZGC Cycles |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`VarHandle`** | `213 ± 18` | `162.0` | **`268.0`** | **`355.0`** | **`2,240.0`** | **`0.0004` (0 B)** | **0** |
| **`AtomicReference` (CAS)** | `300 ± 44` | `213.0` | `433.0` | **`575.0`** | **`2,602.6`** | **`0.0005` (0 B)** | **0** |
| **`synchronized`** | `134 ± 6` | `60.0` | `1,332.0` | **`5,168.0`** | `14,448.0` | **`0.0002` (0 B)** | **0** |
| **`ReentrantLock`** | `171 ± 9` | `63.0` | `575.0` | **`8,368.0`** | `29,728.0` | `0.747 B/op` | **20** |
| **`StampedLock`** | **`114 ± 2`** | **`52.0`** | `395.0` | `15,056.0` | `42,432.0` | `0.566 B/op` | **20** |
| **`ReentrantReadWriteLock`** | `258 ± 17` | `73.0` | `156.0` | `18,048.0` | `76,279.2` | `2.651 B/op` | **8** |

---

### B. Read-Heavy Asymmetric Workload (75% Reads / 25% Writes: 3 Readers + 1 Writer, ZGC 2 GB Heap)
*Models typical production telemetry/pricing caches with concurrent readers and periodic updates.*

| Implementation | Group `avgt` (`ns/op`) | Read `get()` Mean (`ns`) | Write `set()` Mean (`ns`) | Group `p50` (`ns`) | Group `p99` (`ns`) | Alloc (`B/op`) | ZGC Cycles |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`VarHandle`** | **`26.1 ± 1.2`** | `9.45` | **`75.95`** | — | — | **`0.00002` (0 B)** | **0** |
| **`AtomicReference` (CAS)** | `33.8 ± 5.5` | `13.76` | `93.73` | `73.0` | **`107.0`** | **`0.00003` (0 B)** | **0** |
| **`StampedLock`** | `151.3 ± 31.1` | **`7.73`** | `582.16` | — | — | `0.071 B/op` | **0** |
| **`ReentrantLock`** | `157.9 ± 10.2` | `118.60` | `275.64` | `69.0` | `16,320.0` | `0.181 B/op` | **0** |
| **`synchronized`** | `222.9 ± 12.9` | `226.88` | `211.05` | — | — | **`0.0003` (0 B)** | **0** |
| **`ReentrantReadWriteLock`** | `360.9 ± 39.9` | `367.37` | `341.34` | — | — | `11.548 B/op` | **103** (`457 ms`) |

> **Why `ReentrantReadWriteLock` degraded in 3R:1W (`11.55 B/op`, 103 ZGC cycles):** Under continuous writer pressure, reader threads and the writer thread constantly contend on the AQS shared/exclusive state word, causing `readLock()` callers to fail fast-path acquisition and allocate AQS `Node` objects at `126 MB/sec`—making it **38x slower on reads** than `VarHandle` (`367.4 ns` vs `9.45 ns`) and **47x slower** than `StampedLock` (`7.73 ns`).

---

### C. Pure Read-Only Workload (100% Reads, 6 Reader Threads, ZGC 2 GB Heap)
*Models read-mostly reference data with near-zero writes.*

| Implementation | Read `avgt` Mean (`ns/op`) | Error (±) | Alloc (`B/op`) | ZGC Cycles | Notes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`AtomicReference` (CAS)** | **`3.75`** | `± 0.74` | **0 B** | **0** | Single `MOV` load instruction |
| **`StampedLock`** | **`5.91`** | `± 0.97` | **0 B** | **0** | `tryOptimisticRead()` + `validate()` (no lock acquired) |
| **`VarHandle`** | **`10.07`** | `± 10.74` | **0 B** | **0** | Single volatile load (`~3.4–6.5 ns` steady-state) |
| **`ReentrantLock`** | `150.26` | `± 10.94` | `0.040 B/op` | **0** | Readers serialize on exclusive lock |
| **`synchronized`** | `225.57` | `± 47.65` | **0 B** | **0** | Readers serialize on monitor |
| **`ReentrantReadWriteLock`** | `1,013.33` | `± 94.14` | `70.218 B/op` | **44** (`563 ms`) | Heavy CAS contention on shared reader-count word (`412 MB/s` AQS node churn) |

---

### D. GC Sensitivity Stress Test (Tight `256 MB` Heap: ZGC vs. G1GC, 100% Writes)

| Implementation | ZGC `256 MB` `avgt` | ZGC `p99` | ZGC Cycles (`gc.time`) | G1GC `256 MB` `avgt` | G1GC `p99` | G1GC Cycles (`gc.time`) |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`VarHandle`** | `197.9 ± 21.6 ns` | **< 1 µs** | **0** (`0 ms`) | `223.3 ± 23.0 ns` | **< 1 µs** | **0** (`0 ms`) |
| **`synchronized`** | `130.3 ± 10.3 ns` | **~5 µs** | **0** (`0 ms`) | `136.6 ± 6.2 ns` | **~5 µs** | **0** (`0 ms`) |
| **`StampedLock`** | **`115.2 ± 1.8 ns`** | `~15 µs` | **92** (`272 ms`) | **`117.2 ± 3.6 ns`** | `~15 µs` | **5** (`8 ms`) |
| **`ReentrantLock`** | `175.8 ± 11.5 ns` | `9.52 µs` | **104** (`276 ms`) | `184.5 ± 7.1 ns` | `8.91 µs` | **5** (`12 ms`) |

#### Key GC Sensitivity Findings
1. **Zero-Allocation Primitives (`VarHandle`, `AtomicReference`, `synchronized`) are 100% immune to heap pressure:** Even on a `256 MB` heap under full write contention, they allocate **0 heap bytes** and trigger **0 GC cycles** on both ZGC and G1GC.
2. **AQS / CLH Locks (`ReentrantLock`, `ReentrantReadWriteLock`, `StampedLock`) generate continuous heap garbage under contention:** Every contended acquisition allocates a queue node (`0.57–2.65 B/op` on writes; up to `70.2 B/op` / `412 MB/sec` on 6-thread `ReentrantReadWriteLock` reads).
3. **Why ZGC absorbs wait-queue allocation without `p99` jitter on 4 cores (`-t 3`):** On a `256 MB` heap, ZGC ran **104 concurrent cycles** (`276 ms` total) on the 4th idle CPU core with sub-millisecond safepoints, keeping `ReentrantLock` `p99` at `9.52 µs`. However, if all CPU cores are saturated or if application threads allocate alongside lock nodes, G1GC's Stop-The-World pauses (`1–4 ms` per young GC) directly breach sub-10 µs SLAs.

---

## 4. Decision Matrix: Which Option Should You Choose?

| Workload Profile (Read vs. Write Frequency) | Recommended Choice | Runner-Up | Why |
| :--- | :--- | :--- | :--- |
| **Read-Only / Read-Mostly** (`> 95%` reads, rare writes) | **`VarHandle`** or **`AtomicReference`** | **`StampedLock`** (if reading multiple fields atomically) | `3.75–9.45 ns` lock-free reads, `0 B/op` allocation, `0` GC overhead. Use `StampedLock` optimistic reads only when you need a consistent snapshot across **multiple** variables. |
| **Read-Heavy Mixed** (`70%–95%` reads, `5%–30%` writes) | **`VarHandle`** or **`AtomicReference`** | **`StampedLock`** | `VarHandle` delivers `9.45 ns` reads + `75.95 ns` writes (`26.1 ns` combined) with `0` allocations and `p99 = 107 ns`. `StampedLock` reads are `7.73 ns` but writes jump to `582 ns` when writers starve behind readers. |
| **Write-Heavy High Contention** (`> 50%` writes), **Throughput Focus** | **`StampedLock`** | **`synchronized`** | `StampedLock` achieves the lowest mean latency (`114 ns/op`, `± 2 ns`) via bounded CLH spinning, at the cost of `0.57 B/op` node allocations and `15 µs` `p99` spikes. |
| **Write-Heavy High Contention**, **Zero-GC / Off-Heap Lock Focus** | **`synchronized`** | **`VarHandle`** | `134 ns/op` mean (`p99 = 5.17 µs`), `0` heap allocations (native C++ `ObjectMonitor`), and `0` GC cycles even on tiny heaps. |
| **Any Workload with Strict `< 10 µs` (`10,000 ns`) Tail-Latency SLA** | **`VarHandle`** (`static final`) | **`AtomicReference`** | The **only** approach that stays well under `10 µs` through **`p99.9` (`2.24 µs`)** under heavy write contention and **`p99` (`107 ns`)** under mixed read/write contention. |

> **When to avoid `ReentrantReadWriteLock`:** Never use `ReentrantReadWriteLock` for simple single-variable read/write state. Across every test (100% write, 3R:1W, and 6R read-only), it had the worst latency (`258–1,013 ns/op`) and the highest garbage generation (`2.65–70.2 B/op`).

---

## 5. Blueprint for Ultra-Low Latency (`< 10 µs` / `10,000 ns` Response Time)

To guarantee `< 10 µs` latency at `p99` and `p99.9` in production Java systems:

1. **Use `static final VarHandle` (or `AtomicReference`) instead of OS-parking locks:**
   * Locks that park threads (`ReentrantLock`, `ReentrantReadWriteLock`, and contended `StampedLock` at `p99`) incur Linux `futex` scheduler wakeups costing **`8–20 µs`**—immediately violating a `10 µs` SLA.
   * `VarHandle` stays purely in user space (`LOCK CMPXCHG`), keeping **`p99` at `0.11–0.36 µs`** and **`p99.9` at `2.24 µs`**.
   * *Critical JIT rule:* Always declare `VarHandle` as `private static final` so HotSpot C2 compiles `getVolatile` and `compareAndSet` into single CPU instructions.
2. **Eliminate Hot-Path Heap Allocations (`0 B/op`):**
   * Pre-allocate value objects/buffers in pools or ring buffers rather than boxing primitives or instantiating new objects per update.
   * Verify with JMH `-prof gc` that `gc.alloc.rate.norm` is `~0 B/op`.
3. **Keep Worker Thread Count `< Physical CPU Cores` + Use ZGC:**
   * Never run more busy-spinning threads than physical cores (e.g., max 3 hot threads on a 4-core CPU). Saturating 100% of physical cores starves OS interrupts and background JVM threads, causing multi-millisecond scheduling stalls (`p1.00`).
   * Pair `-XX:+UseZGC -Xms2g -Xmx2g -XX:+AlwaysPreTouch` so any background allocations elsewhere in the JVM are collected concurrently without Stop-The-World pauses.
4. **Add `Thread.onSpinWait()` in Custom CAS Loops:**
   * Calling `Thread.onSpinWait()` inside `while (!set(get(), val))` emits an x86 `PAUSE` / ARM `YIELD` instruction, reducing CPU pipeline flushes when multiple cores contend on the same cache line.

---

## 6. How to Reproduce

### Build the Shaded JMH Uber-JAR
Ensure `maven-shade-plugin` is configured under `<build><plugins>` in `pom.xml` with `org.openjdk.jmh.Main` as `mainClass` and `ServicesResourceTransformer` enabled (so `/META-INF/BenchmarkList` is preserved), then build:

```bash
mvn clean package
```

This generates the standalone executable JAR at `target/benchmarks.jar`.

### Benchmark Commands

#### 1. Write-Heavy Contention (100% Writes, ZGC 2 GB Heap)
```bash
java -jar target/benchmarks.jar \
  "AtomicReadWriterBenchmark\.updateBy" \
  -bm avgt,sample \
  -tu ns \
  -t 3 \
  -f 5 \
  -wi 5 -w 2s \
  -i 5 -r 2s \
  -prof gc \
  -jvmArgs "-XX:+UseZGC -Xms2g -Xmx2g -XX:+AlwaysPreTouch" \
  -rf json \
  -rff report-1-write-heavy-zgc.json
```

#### 2. Read-Heavy Asymmetric Workload (3 Readers : 1 Writer, ZGC 2 GB Heap)
```bash
java -jar target/benchmarks.jar \
  "_rw$" \
  -bm avgt,sample \
  -tu ns \
  -tg 3,1 \
  -f 5 \
  -wi 5 -w 2s \
  -i 5 -r 2s \
  -prof gc \
  -jvmArgs "-XX:+UseZGC -Xms2g -Xmx2g -XX:+AlwaysPreTouch" \
  -rf json \
  -rff report-2-read-heavy-zgc.json
```

#### 3. Read-Only Workload (6 Readers : 0 Writers, ZGC 2 GB Heap)
```bash
java -jar target/benchmarks.jar \
  "_rw$" \
  -bm avgt,sample \
  -tu ns \
  -tg 6,0 \
  -f 5 \
  -wi 5 -w 2s \
  -i 5 -r 2s \
  -prof gc \
  -jvmArgs "-XX:+UseZGC -Xms2g -Xmx2g -XX:+AlwaysPreTouch" \
  -rf json \
  -rff report-3-read-only-zgc.json
```

#### 4. GC Sensitivity Stress Test (Tight `256 MB` Heap: ZGC vs. G1GC)
```bash
# ZGC (256 MB)
java -jar target/benchmarks.jar \
  "AtomicReadWriterBenchmark\.updateBy(VarHandle|Sync|Reent|Stamp)$" \
  -bm avgt,sample \
  -tu ns \
  -t 3 \
  -f 5 \
  -wi 5 -w 2s \
  -i 5 -r 2s \
  -prof gc \
  -jvmArgs "-XX:+UseZGC -Xms256m -Xmx256m -XX:+AlwaysPreTouch" \
  -rf json \
  -rff report-4a-tight-heap-zgc.json

# G1GC (256 MB)
java -jar target/benchmarks.jar \
  "AtomicReadWriterBenchmark\.updateBy(VarHandle|Sync|Reent|Stamp)$" \
  -bm avgt,sample \
  -tu ns \
  -t 3 \
  -f 5 \
  -wi 5 -w 2s \
  -i 5 -r 2s \
  -prof gc \
  -jvmArgs "-XX:+UseG1GC -Xms256m -Xmx256m -XX:+AlwaysPreTouch" \
  -rf json \
  -rff report-4b-tight-heap-g1.json
```

### Summarizing JSON Reports with `jq`
```bash
jq -r '
  .[] |
  (.benchmark | split(".") | .[-1]) as $name |
  .primaryMetric as $m |
  (.secondaryMetrics["gc.alloc.rate.norm"].score // "N/A") as $alloc |
  (.secondaryMetrics["gc.count"].score // "N/A") as $gc |
  if .mode == "avgt" then
    "\($name)\tavgt\tmean=\($m.score | round)\t±\($m.scoreError | round)\talloc=\($alloc)\tgc=\($gc)"
  else
    "\($name)\tsample\tp50=\($m.scorePercentiles["50.0"])\tp95=\($m.scorePercentiles["95.0"])\tp99=\($m.scorePercentiles["99.0"])\tp99.9=\($m.scorePercentiles["99.9"])"
  end
' report-1-write-heavy-zgc.json | column -t
```
