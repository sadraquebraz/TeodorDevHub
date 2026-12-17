package com.devhub.ui;

/**
 * Cronômetro de uma tarefa: acumula o tempo entre play e pause.
 * Vive só na memória; se o Teodor fechar, o tempo em andamento é perdido.
 */
final class TaskTimer {

    private final String key;
    private final String summary;
    private long accumulatedNanos;
    /** nanoTime do último play; 0 quando pausado. */
    private long runningSince;

    TaskTimer(String key, String summary) {
        this.key = key;
        this.summary = summary;
    }

    String key() {
        return key;
    }

    String summary() {
        return summary;
    }

    boolean isRunning() {
        return runningSince != 0;
    }

    void start() {
        if (!isRunning()) {
            runningSince = System.nanoTime();
        }
    }

    void pause() {
        if (isRunning()) {
            accumulatedNanos += System.nanoTime() - runningSince;
            runningSince = 0;
        }
    }

    long elapsedSeconds() {
        long nanos = accumulatedNanos + (isRunning() ? System.nanoTime() - runningSince : 0);
        return nanos / 1_000_000_000L;
    }

    /** Tempo a lançar: arredondado para cima ao minuto (o Jira trabalha em minutos), mínimo de 1 minuto. */
    long billableSeconds() {
        long minutes = Math.max(1, (elapsedSeconds() + 59) / 60);
        return minutes * 60;
    }

    /** Formato do relógio do cronômetro, HH:MM:SS. */
    static String clock(long seconds) {
        long safe = Math.max(0, seconds);
        return String.format("%02d:%02d:%02d", safe / 3600, (safe % 3600) / 60, safe % 60);
    }
}
