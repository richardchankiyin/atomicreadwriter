package com.richard;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock.ReadLock;
import java.util.concurrent.locks.ReentrantReadWriteLock.WriteLock;
import java.util.concurrent.locks.StampedLock;

public interface AtomicReadWriter<V> {
	public static final int RETRY_MAX = Integer.MAX_VALUE;
	public V get();
	public boolean set(V previous, V tobeUpdated);
	public default void set(V tobeUpdated) {
		int retryCount = 0;
		
		boolean finished = false;
		while (true) {
			V previous = get();
			finished = set(previous, tobeUpdated);
			if (finished == true) {
				return;
			}
			retryCount++;
			if (retryCount == RETRY_MAX) {
				return;
			}
		}
	}
}

class CASAtomicReadWriter<V> implements AtomicReadWriter<V> {

	private AtomicReference<V> ref;
	public CASAtomicReadWriter(V init) {
		this.ref = new AtomicReference<>(init);			
	}
	
	@Override
	public V get() {
		return ref.get();
	}

	@Override
	public boolean set(V previous, V tobeUpdated) {
		return ref.compareAndSet(previous, tobeUpdated);
	}

}

class VarHandleAtomicReadWriter<V> implements AtomicReadWriter<V> {

	
	@SuppressWarnings("unused")
	private volatile V value;
	private static final VarHandle vh;
	
    static {
        try {
            vh = MethodHandles.lookup().findVarHandle(
                VarHandleAtomicReadWriter.class, "value", Object.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
	
	public VarHandleAtomicReadWriter(V init) {
		this.value = init;
	}
	
	
	@Override
	public V get() {
		return (V)vh.getVolatile(this);
	}

	@Override
	public boolean set(V previous, V tobeUpdated) {
		return vh.compareAndSet(this,previous,tobeUpdated);
	}
	
}



class SynchronizedReadWriter<V> implements AtomicReadWriter<V> {

	private V value;
	public SynchronizedReadWriter(V init) {
		this.value = init;
	}
	
	@Override
	public V get() {
		synchronized(this) {
			return this.value;
		}
	}

	@Override
	public boolean set(V previous, V tobeUpdated) {
		synchronized(this) {
			if (this.value == previous) {
				this.value = tobeUpdated;
				return true;
			} else {
				return false;
			}
		}
	}
	
}

class ReentranceReadWriteLockReadWriter<V> implements AtomicReadWriter<V> {

	private V value;
	private ReentrantReadWriteLock lock;
	
	public ReentranceReadWriteLockReadWriter(V init) {
		this.value = init;
		this.lock = new ReentrantReadWriteLock();
	}
	
	@Override
	public V get() {
		ReadLock rlock = lock.readLock();
		try {
			rlock.lock();
			return this.value;
		} finally {
			if (rlock != null) {
				rlock.unlock();
			}
		}		
	}

	@Override
	public boolean set(V previous, V tobeUpdated) {
		WriteLock wlock = lock.writeLock();
		try {
			wlock.lock();
			if (this.value == previous) {
				this.value = tobeUpdated;
				return true;
			} else {
				return false;
			}
		} finally {
			if (wlock != null) {
				wlock.unlock();
			}
		}
	}
	
}


class ReentranceLockReadWriter<V> implements AtomicReadWriter<V> {

    private V value;
    private final ReentrantLock lock = new ReentrantLock();

    public ReentranceLockReadWriter(V init) {
        this.value = init;
    }

    @Override
    public V get() {
        lock.lock();
        try {
            return this.value;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean set(V previous, V tobeUpdated) {
        lock.lock();
        try {
            if (this.value == previous) {
                this.value = tobeUpdated;
                return true;
            }
            return false;
        } finally {
            lock.unlock();
        }
    }
}


class StampedLockReadWriter<V> implements AtomicReadWriter<V> {

    private volatile V value;
    private final StampedLock lock = new StampedLock();

    public StampedLockReadWriter(V init) {
        this.value = init;
    }

    @Override
    public V get() {
        long stamp = lock.tryOptimisticRead();
        V current = this.value;
        if (!lock.validate(stamp)) {
            stamp = lock.readLock();
            try {
                current = this.value;
            } finally {
                lock.unlockRead(stamp);
            }
        }
        return current;
    }

    @Override
    public boolean set(V previous, V tobeUpdated) {
        long stamp = lock.writeLock();
        try {
            if (this.value == previous) {
                this.value = tobeUpdated;
                return true;
            }
            return false;
        } finally {
            lock.unlockWrite(stamp);
        }
    }
}
