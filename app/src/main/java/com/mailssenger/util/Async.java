package com.mailssenger.util;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny IO executor for work that does not belong in the repository (for
 * example reading user-picked attachment URIs before a send). Results must be
 * posted back to the main thread by the caller.
 */
public final class Async {

    private static final ExecutorService IO = Executors.newCachedThreadPool();

    private Async() {
    }

    public static void run(Runnable task) {
        IO.execute(task);
    }
}
