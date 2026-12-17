package com.devhub.ui;

import com.devhub.color.SeedScheme;
import com.devhub.config.ConfigStore;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Temas de cor do Teodor. A base css/theme-base.css define todas as variáveis -dh-* com o tema escuro;
 * o tema escolhido sobrescreve essas variáveis. O tema "personalizado" é gerado a partir de uma cor
 * (Material 3) e gravado em ~/.devhub/themes/.
 */
public final class ThemeManager {

    /** id é gravado no config.json; name aparece na tela de configurações. */
    public record Theme(String id, String name) {
    }

    public static final String DEFAULT_ID = "escuro";
    public static final String GENERATED_ID = "personalizado";

    /** Paletas completas (fundo, superfícies, bordas, textos, botões e destaques), no estilo dos temas do Bootstrap. */
    public static final List<Theme> THEMES = List.of(
            new Theme("escuro", "Escuro (padrão)"),
            new Theme("claro", "Claro"),
            new Theme("oceano", "Oceano"),
            new Theme("floresta", "Floresta"),
            new Theme("ametista", "Ametista"),
            new Theme("ambar", "Âmbar"),
            new Theme("dracula", "Dracula"),
            new Theme(GENERATED_ID, "Personalizado (a partir de uma cor)"));

    private static volatile String current = DEFAULT_ID;
    /** URL do CSS gerado pela última chamada a {@link #generate(String, boolean)}; null se nunca gerado. */
    private static volatile String generatedUrl;

    private ThemeManager() {
    }

    /**
     * Aplica o tema salvo na configuração. Para o tema personalizado, gera o CSS antes de selecioná-lo,
     * porque ele depende da cor-semente e do modo gravados.
     */
    public static void useConfig(com.devhub.config.AppConfig config) {
        if (GENERATED_ID.equals(config.theme)) {
            generate(config.themeSeed, config.themeDark);
        }
        select(config.theme);
    }

    /** Escolhe o tema usado nas próximas janelas e diálogos. IDs desconhecidos caem no padrão. */
    public static void select(String id) {
        current = THEMES.stream().anyMatch(t -> t.id().equals(id)) ? id : DEFAULT_ID;
    }

    public static String current() {
        return current;
    }

    /**
     * Gera o tema a partir de uma cor-semente (#RRGGBB), no modo claro ou escuro. Grava o CSS em
     * ~/.devhub/themes/ com nome derivado do conteúdo, para o JavaFX não reutilizar uma versão antiga.
     */
    public static void generate(String seedHex, boolean dark) {
        try {
            Map<String, Integer> roles = SeedScheme.generate(parseSeed(seedHex), dark);
            String css = toCss(roles);
            Path dir = ConfigStore.baseDir().resolve("themes");
            Files.createDirectories(dir);
            Path file = dir.resolve("personalizado-" + Integer.toHexString(css.hashCode()) + ".css");
            Files.writeString(file, css, StandardCharsets.UTF_8);
            generatedUrl = file.toUri().toURL().toExternalForm();
        } catch (IOException | RuntimeException e) {
            // Sem CSS gerado, o tema personalizado cai no padrão em stylesheets().
            generatedUrl = null;
        }
    }

    /** Folhas de estilo do tema atual, na ordem de precedência (a última vence). */
    public static List<String> stylesheets() {
        String themeCss;
        if (GENERATED_ID.equals(current) && generatedUrl != null) {
            themeCss = generatedUrl;
        } else {
            themeCss = url("/css/themes/theme-" + (GENERATED_ID.equals(current) ? DEFAULT_ID : current) + ".css");
        }
        return List.of(url("/css/theme-base.css"), themeCss);
    }

    /** Troca o tema nas janelas abertas que usam a base do Teodor (principal, configurações, diálogos). */
    public static void applyToOpenWindows() {
        for (Window window : Window.getWindows()) {
            Scene scene = window.getScene();
            if (scene != null && scene.getStylesheets().stream().anyMatch(s -> s.contains("theme-base"))) {
                scene.getStylesheets().setAll(stylesheets());
            }
        }
    }

    /** Aplica o tema atual a um diálogo. */
    public static void apply(DialogPane pane) {
        pane.getStylesheets().setAll(stylesheets());
    }

    public static String nameOf(String id) {
        return THEMES.stream().filter(t -> t.id().equals(id)).map(Theme::name).findFirst().orElse(THEMES.get(0).name());
    }

    public static String idOf(String name) {
        return THEMES.stream().filter(t -> t.name().equals(name)).map(Theme::id).findFirst().orElse(DEFAULT_ID);
    }

    /** Converte os papéis do Material 3 nas variáveis -dh-* usadas pelo Teodor. */
    private static String toCss(Map<String, Integer> r) {
        StringBuilder css = new StringBuilder("/* Tema gerado pelo Teodor a partir de uma cor (Material 3). */\n.root {\n");
        var vars = new java.util.LinkedHashMap<String, String>();
        vars.put("-dh-bg", hex(r, "surface"));
        vars.put("-dh-surface", hex(r, "surfaceContainer"));
        vars.put("-dh-surface-alt", hex(r, "surfaceContainerLow"));
        vars.put("-dh-surface-head", hex(r, "surfaceContainerHigh"));
        vars.put("-dh-surface-input", hex(r, "surfaceContainerHigh"));
        vars.put("-dh-surface-hover", hex(r, "surfaceContainerHighest"));
        vars.put("-dh-border", hex(r, "outlineVariant"));
        vars.put("-dh-border-input", hex(r, "outline"));
        vars.put("-dh-text", hex(r, "onSurface"));
        vars.put("-dh-text-strong", hex(r, "onSurface"));
        vars.put("-dh-text-head", hex(r, "onSurface"));
        vars.put("-dh-text-muted", hex(r, "onSurfaceVariant"));
        vars.put("-dh-text-subtle", hex(r, "outline"));
        vars.put("-dh-btn", hex(r, "surfaceContainerHighest"));
        vars.put("-dh-btn-hover", hex(r, "surfaceVariant"));
        vars.put("-dh-btn-text", hex(r, "onSurface"));
        vars.put("-dh-on-accent", hex(r, "onPrimary"));
        vars.put("-dh-accent", hex(r, "primary"));
        vars.put("-dh-accent-hover", hex(r, "primaryHover"));
        vars.put("-dh-accent-text", hex(r, "primary"));
        vars.put("-dh-selection", hex(r, "primaryContainer"));
        vars.put("-dh-focus", hex(r, "primary"));
        vars.put("-dh-progress", hex(r, "primary"));
        vars.put("-dh-ok", hex(r, "ok"));
        vars.put("-dh-warn", hex(r, "warn"));
        vars.put("-dh-warn-bg", hex(r, "warnBg"));
        vars.put("-dh-error", hex(r, "error"));
        vars.put("-dh-info", hex(r, "info"));
        vars.put("-dh-change", hex(r, "change"));
        vars.put("-dh-scroll", hex(r, "outlineVariant"));
        // A marca é uma arte escura fixa: a placa atrás dela não muda com o tema.
        vars.put("-dh-logo-plate", "#0b0e14");
        vars.forEach((name, value) -> css.append("    ").append(name).append(": ").append(value).append(";\n"));
        return css.append("}\n").toString();
    }

    private static String hex(Map<String, Integer> roles, String role) {
        return String.format("#%06x", roles.get(role) & 0xFFFFFF);
    }

    private static int parseSeed(String seedHex) {
        String digits = seedHex == null ? "" : seedHex.trim().replaceFirst("^#", "");
        if (!digits.matches("[0-9A-Fa-f]{6}")) {
            throw new IllegalArgumentException("Cor inválida: " + seedHex);
        }
        return 0xFF000000 | Integer.parseInt(digits, 16);
    }

    private static String url(String path) {
        return Objects.requireNonNull(ThemeManager.class.getResource(path), path).toExternalForm();
    }
}
