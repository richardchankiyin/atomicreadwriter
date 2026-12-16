package com.richard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/**
 * Unit Test
 */
public class AtomicReadWriterTest {

    @Test
    public void casShouldReadandWriteProperly() {
        AtomicReadWriter<Integer> arw = new CASAtomicReadWriter<Integer>(Integer.valueOf(1));
        assertEquals(1,arw.get());
        assertTrue(arw.set(Integer.valueOf(1), Integer.valueOf(2)));
        assertEquals(2,arw.get());
        arw.set(Integer.valueOf(3));
        assertEquals(3,arw.get());
    }
    
    @Test
    public void varHandleShouldReadandWriteProperly() {
    	 AtomicReadWriter<Integer> arw = new VarHandleAtomicReadWriter<Integer>(Integer.valueOf(1));
         assertEquals(1,arw.get());
         assertTrue(arw.set(Integer.valueOf(1), Integer.valueOf(2)));
         assertEquals(2,arw.get());
         arw.set(Integer.valueOf(3));
         assertEquals(3,arw.get());
    }
    
    @Test
    public void synchronizedShouldReadandWriteProperly() {
        AtomicReadWriter<Integer> arw = new SynchronizedReadWriter<Integer>(Integer.valueOf(1));
        assertEquals(1,arw.get());
        assertTrue(arw.set(Integer.valueOf(1), Integer.valueOf(2)));
        assertEquals(2,arw.get());
        arw.set(Integer.valueOf(3));
        assertEquals(3,arw.get());
    }
    
    @Test
    public void reentrantreadwritelockShouldReadandWriteProperly() {
        AtomicReadWriter<Integer> arw = new ReentranceReadWriteLockReadWriter<Integer>(Integer.valueOf(1));
        assertEquals(1,arw.get());
        assertTrue(arw.set(Integer.valueOf(1), Integer.valueOf(2)));
        assertEquals(2,arw.get());
        arw.set(Integer.valueOf(3));
        assertEquals(3,arw.get());
    }
    
    @Test
    public void reentrantlockShouldReadandWriteProperly() {
        AtomicReadWriter<Integer> arw = new ReentranceLockReadWriter<Integer>(Integer.valueOf(1));
        assertEquals(1,arw.get());
        assertTrue(arw.set(Integer.valueOf(1), Integer.valueOf(2)));
        assertEquals(2,arw.get());
        arw.set(Integer.valueOf(3));
        assertEquals(3,arw.get());
    }
    
    @Test
    public void stampedlockShouldReadandWriteProperly() {
        AtomicReadWriter<Integer> arw = new StampedLockReadWriter<Integer>(Integer.valueOf(1));
        assertEquals(1,arw.get());
        assertTrue(arw.set(Integer.valueOf(1), Integer.valueOf(2)));
        assertEquals(2,arw.get());
        arw.set(Integer.valueOf(3));
        assertEquals(3,arw.get());
    }
    
    
    @Test
    public void testUpdateMultipleThread() throws Exception {
    	testUpdateMultipleThreadTemplate(new CASAtomicReadWriter<Integer>(Integer.valueOf(1)));
    	testUpdateMultipleThreadTemplate(new VarHandleAtomicReadWriter<Integer>(Integer.valueOf(1)));
    	testUpdateMultipleThreadTemplate(new SynchronizedReadWriter<Integer>(Integer.valueOf(1)));
    	testUpdateMultipleThreadTemplate(new ReentranceReadWriteLockReadWriter<Integer>(Integer.valueOf(1)));
    	testUpdateMultipleThreadTemplate(new ReentranceLockReadWriter<Integer>(Integer.valueOf(1)));
    	testUpdateMultipleThreadTemplate(new StampedLockReadWriter<Integer>(Integer.valueOf(1)));
    }
    
    
    public void testUpdateMultipleThreadTemplate(AtomicReadWriter<Integer> arw) throws Exception {
    	AtomicInteger updateCount = new AtomicInteger(0);
    	Thread t1 = new Thread(()->{
    		arw.set(1);
    		updateCount.incrementAndGet();
    	});
    	Thread t2 = new Thread(()->{
    		arw.set(2);
    		updateCount.incrementAndGet();
    	});
    	Thread t3 = new Thread(()->{
    		arw.set(3);
    		updateCount.incrementAndGet();
    	});
    	t1.start();
    	t2.start();
    	t3.start();
    	
    	t1.join();
    	t2.join();
    	t3.join();
    	
    	assertEquals(3, updateCount.get());
    }
    
}
