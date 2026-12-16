package com.richard;

import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.OptionsBuilder;

public class AtomicReadWriterBenchmarkRunner {
    public static void main(String[] args) throws Exception {
         new Runner(new OptionsBuilder().include(AtomicReadWriterBenchmark.class.getSimpleName()).build()).run();
    }
}
