package com.richard;


import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Group;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;

import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;



@BenchmarkMode({Mode.AverageTime, Mode.SampleTime})
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 4)
@Measurement(iterations = 5, time = 4)
@Fork(value = 2, jvmArgs = "-XX:+UseZGC")
@Threads(4) // or Threads.MAX for all available processors
@State(Scope.Benchmark)
public class AtomicReadWriterBenchmark {
	
    @State(Scope.Thread)
    public static class ThreadCounter {
        int val = 0;

        public Integer next() {
            val = (val + 1) & 127; // Cycles deterministically 0 -> 1 -> ... -> 127 -> 0
            return Integer.valueOf(val); // Always hits JVM IntegerCache (-128..127)
        }
    }
	

	private AtomicReadWriter<Integer> casarw;
	private AtomicReadWriter<Integer> vharw;
	private AtomicReadWriter<Integer> syncarw;
	private AtomicReadWriter<Integer> reentrwarw;
	private AtomicReadWriter<Integer> reentarw;
	private AtomicReadWriter<Integer> stamparw;
	
	@Setup(Level.Trial)
	public void setup() {
		casarw = new CASAtomicReadWriter<Integer>(Integer.valueOf(1));
		vharw = new VarHandleAtomicReadWriter<Integer>(Integer.valueOf(1));
		syncarw = new SynchronizedReadWriter<Integer>(Integer.valueOf(1));
		reentrwarw = new ReentranceReadWriteLockReadWriter<Integer>(Integer.valueOf(1));
		reentarw = new ReentranceLockReadWriter<Integer>(Integer.valueOf(1));
		stamparw = new StampedLockReadWriter<Integer>(Integer.valueOf(1));
	}
	
	@Benchmark
	public void updateByCAS(ThreadCounter tc) {
		casarw.set(tc.next());
	}
	
	@Benchmark
	public void updateByVarHandle(ThreadCounter tc) {
		vharw.set(tc.next());
	}
	
	@Benchmark
	public void updateBySync(ThreadCounter tc) {
		syncarw.set(tc.next());
	}
	
	@Benchmark
	public void updateByReentRW(ThreadCounter tc) {
		reentrwarw.set(tc.next());
	}
	
	@Benchmark
	public void updateByReent(ThreadCounter tc) {
		reentarw.set(tc.next());
	}
	
	@Benchmark
	public void updateByStamp(ThreadCounter tc) {
		stamparw.set(tc.next());
	}
	
	// --- Read-Heavy Workload (e.g. 3 Readers : 1 Writer via -tg 3,1) ---
	@Benchmark @Group("cas_rw")     public void casGet(Blackhole bh)          { bh.consume(casarw.get()); }
	@Benchmark @Group("cas_rw")     public void casSet(ThreadCounter tc)      { casarw.set(tc.next()); }

	@Benchmark @Group("vh_rw")      public void vhGet(Blackhole bh)           { bh.consume(vharw.get()); }
	@Benchmark @Group("vh_rw")      public void vhSet(ThreadCounter tc)       { vharw.set(tc.next()); }

	@Benchmark @Group("sync_rw")    public void syncGet(Blackhole bh)         { bh.consume(syncarw.get()); }
	@Benchmark @Group("sync_rw")    public void syncSet(ThreadCounter tc)     { syncarw.set(tc.next()); }

	@Benchmark @Group("reent_rw")   public void reentGet(Blackhole bh)        { bh.consume(reentarw.get()); }
	@Benchmark @Group("reent_rw")   public void reentSet(ThreadCounter tc)    { reentarw.set(tc.next()); }

	@Benchmark @Group("reentrw_rw") public void reentRWGet(Blackhole bh)      { bh.consume(reentrwarw.get()); }
	@Benchmark @Group("reentrw_rw") public void reentRWSet(ThreadCounter tc)  { reentrwarw.set(tc.next()); }

	@Benchmark @Group("stamp_rw")   public void stampGet(Blackhole bh)        { bh.consume(stamparw.get()); }
	@Benchmark @Group("stamp_rw")   public void stampSet(ThreadCounter tc)    { stamparw.set(tc.next()); }

}
