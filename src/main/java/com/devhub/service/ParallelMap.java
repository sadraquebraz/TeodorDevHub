package com.devhub.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;

/**
 * Aplica uma função a cada item em paralelo, mantendo a ordem da lista.
 * Usado para as buscas de build por projeto, que são independentes entre si.
 * Erros são relançados como RuntimeException com a mensagem original, como antes.
 */
final class ParallelMap {

    /** Limite de chamadas simultâneas, para não sobrecarregar o servidor de build. */
    static final int THREADS = 8;

    private ParallelMap() {
    }

    static <T, R> List<R> map(List<T> items, Function<T, R> fn) {
        if (items.isEmpty()) {
            return List.of();
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(THREADS, items.size()), r -> {
            Thread t = new Thread(r, "devhub-build-fetch");
            t.setDaemon(true);
            return t;
        });
        try {
            List<Future<R>> futures = new ArrayList<>(items.size());
            for (T item : items) {
                futures.add(pool.submit(() -> fn.apply(item)));
            }
            List<R> results = new ArrayList<>(items.size());
            for (Future<R> future : futures) {
                try {
                    results.add(future.get());
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof RuntimeException runtime) {
                        throw runtime;
                    }
                    throw new IllegalStateException(cause.getMessage(), cause);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Busca de builds interrompida", e);
                }
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
