package com.documentflow.ingestion.parser.pdf;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Executa uma tarefa sem deixar quem chama esperar além do prazo. O Java não mata uma thread: uma tarefa
 * que ignore a interrupção continua rodando, e por isso o número delas é limitado. Com todas ocupadas, a
 * próxima é recusada com {@link java.util.concurrent.RejectedExecutionException}.
 */
final class TimeLimit {

    private final ExecutorService executor;

    TimeLimit(int threads) {
        this.executor = new ThreadPoolExecutor(0, threads, 30, TimeUnit.SECONDS, new SynchronousQueue<>(),
                Thread.ofPlatform().daemon().name("pdf-", 1).factory());
    }

    <T> T call(Callable<T> task, Duration budget) throws ExecutionException, InterruptedException, TimeoutException {
        Future<T> future = executor.submit(task);
        try {
            return future.get(budget.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException | InterruptedException e) {
            future.cancel(true);
            throw e;
        }
    }
}
