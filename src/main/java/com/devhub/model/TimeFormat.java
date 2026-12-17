package com.devhub.model;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conversão de tempo no formato usado pelo Jira ("1h 30m", "45m", "1,5h"). */
public final class TimeFormat {

    private static final Pattern HOURS = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*h");
    private static final Pattern MINUTES = Pattern.compile("(\\d+)\\s*m");

    private TimeFormat() {
    }

    /** Converte o texto digitado em segundos. Lança IllegalArgumentException se inválido. */
    public static long parseToSeconds(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Informe o tempo (ex.: 1h 30m).");
        }
        String normalized = text.trim().toLowerCase(Locale.ROOT);
        long seconds = 0;
        boolean found = false;

        Matcher hours = HOURS.matcher(normalized);
        if (hours.find()) {
            seconds += Math.round(Double.parseDouble(hours.group(1).replace(',', '.')) * 3600);
            found = true;
        }
        Matcher minutes = MINUTES.matcher(normalized);
        if (minutes.find()) {
            seconds += Long.parseLong(minutes.group(1)) * 60;
            found = true;
        }
        if (!found || seconds <= 0) {
            throw new IllegalArgumentException("Tempo inválido: \"" + text + "\". Use formatos como 1h 30m ou 45m.");
        }
        return seconds;
    }

    /** Formata segundos como "2h 05m". */
    public static String format(long seconds) {
        long safe = Math.max(0, seconds);
        return String.format(Locale.ROOT, "%dh %02dm", safe / 3600, (safe % 3600) / 60);
    }
}
