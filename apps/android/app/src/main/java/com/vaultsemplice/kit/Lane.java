package com.vaultsemplice.kit;

import java.util.concurrent.BlockingDeque;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingDeque;

/** A thread of its own for work that must not stop the screen. last: the newest request goes first. */
public final class Lane {
    private final BlockingDeque<Runnable> q = new LinkedBlockingDeque<>(); private final boolean last;
    public Lane(String name, boolean last) { this.last = last; var t = new Thread(null, () -> { while (true) try { q.take().run(); } catch (InterruptedException e) { return; } }, name, 64L << 20); t.setDaemon(true); t.setPriority(Thread.NORM_PRIORITY - 1); t.start(); }
    public <T> CompletableFuture<T> run(Callable<T> f) { var r = new CompletableFuture<T>(); Runnable go = () -> { try { r.complete(f.call()); } catch (Throwable e) { r.completeExceptionally(e); } }; if (last) q.addFirst(go); else q.addLast(go); return r; }
    /** Waits for the answer: only from a thread that is not the one of the screen. */
    public static <T> T get(CompletableFuture<T> f) throws Exception { try { return f.get(); } catch (java.util.concurrent.ExecutionException e) { throw bare(e); } }
    /** The error itself, without the wrappers. */
    public static Exception bare(Throwable e) { while ((e instanceof java.util.concurrent.ExecutionException || e instanceof java.util.concurrent.CompletionException) && e.getCause() != null) e = e.getCause(); return e instanceof Exception x ? x : new Failure(e); }
    /** An error of the machine, such as memory that is not enough. */
    public static final class Failure extends Exception { public Failure(Throwable e) { super(e); } }
}
