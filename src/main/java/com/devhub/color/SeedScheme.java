package com.devhub.color;

import com.devhub.color.hct.Hct;
import com.devhub.color.palettes.TonalPalette;
import com.devhub.color.utils.MathUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Gera um esquema de cores claro ou escuro a partir de uma cor-semente, seguindo o Material 3
 * (variante Tonal Spot). Os cálculos de HCT e de paletas tonais vêm da Material Color Utilities
 * (Google, Apache License 2.0), copiada para o pacote {@code com.devhub.color}.
 *
 * <p>Os tons de cada papel seguem a especificação do Material 3 (ColorSpec2021):
 * no tema escuro os papéis de destaque ficam em tons claros; no tema claro, em tons escuros.
 */
public final class SeedScheme {

    private SeedScheme() {
    }

    /** Papéis gerados, em ARGB, pelo nome do papel no Material 3 (ex.: "primary", "onSurface"). */
    public static Map<String, Integer> generate(int seedArgb, boolean dark) {
        Hct seed = Hct.fromInt(seedArgb);
        double hue = seed.getHue();

        TonalPalette primary = TonalPalette.fromHueAndChroma(hue, 36.0);
        TonalPalette secondary = TonalPalette.fromHueAndChroma(hue, 16.0);
        TonalPalette tertiary = TonalPalette.fromHueAndChroma(MathUtils.sanitizeDegreesDouble(hue + 60.0), 24.0);
        TonalPalette neutral = TonalPalette.fromHueAndChroma(hue, 6.0);
        TonalPalette neutralVariant = TonalPalette.fromHueAndChroma(hue, 8.0);
        TonalPalette error = TonalPalette.fromHueAndChroma(25.0, 84.0);

        Map<String, Integer> roles = new LinkedHashMap<>();

        // Destaque principal, secundário, terciário e erro: par "cor" + "on-cor" + container.
        pair(roles, "primary", primary, dark, 80, 40, 20, 100, 30, 90, 90, 30);
        pair(roles, "secondary", secondary, dark, 80, 40, 20, 100, 30, 90, 90, 30);
        pair(roles, "tertiary", tertiary, dark, 80, 40, 20, 100, 30, 90, 90, 30);
        pair(roles, "error", error, dark, 80, 40, 20, 100, 30, 90, 90, 30);

        // Superfícies (paleta neutra).
        roles.put("surface", neutral.tone(dark ? 6 : 98));
        roles.put("background", neutral.tone(dark ? 6 : 98));
        roles.put("onSurface", neutral.tone(dark ? 90 : 10));
        roles.put("onBackground", neutral.tone(dark ? 90 : 10));
        roles.put("surfaceContainerLowest", neutral.tone(dark ? 4 : 100));
        roles.put("surfaceContainerLow", neutral.tone(dark ? 10 : 96));
        roles.put("surfaceContainer", neutral.tone(dark ? 12 : 94));
        roles.put("surfaceContainerHigh", neutral.tone(dark ? 17 : 92));
        roles.put("surfaceContainerHighest", neutral.tone(dark ? 22 : 90));
        roles.put("inverseSurface", neutral.tone(dark ? 90 : 20));
        roles.put("inverseOnSurface", neutral.tone(dark ? 20 : 95));
        roles.put("inversePrimary", primary.tone(dark ? 40 : 80));

        // Variantes e contornos (paleta neutra-variante).
        roles.put("surfaceVariant", neutralVariant.tone(dark ? 30 : 90));
        roles.put("onSurfaceVariant", neutralVariant.tone(dark ? 80 : 30));
        roles.put("outline", neutralVariant.tone(dark ? 60 : 50));
        roles.put("outlineVariant", neutralVariant.tone(dark ? 30 : 80));

        // Apoio para o Teodor: hover do destaque e cores de estado.
        // O Material 3 não define sucesso, aviso, informação nem "mudança"; usam-se matizes fixos
        // com o mesmo cálculo de tons, para manter o contraste previsível nos dois modos.
        roles.put("primaryHover", primary.tone(dark ? 72 : 34));
        roles.put("ok", TonalPalette.fromHueAndChroma(145.0, 48.0).tone(dark ? 80 : 40));
        roles.put("warn", TonalPalette.fromHueAndChroma(85.0, 70.0).tone(dark ? 85 : 40));
        roles.put("warnBg", TonalPalette.fromHueAndChroma(85.0, 70.0).tone(dark ? 20 : 92));
        roles.put("info", TonalPalette.fromHueAndChroma(250.0, 60.0).tone(dark ? 75 : 40));
        roles.put("change", TonalPalette.fromHueAndChroma(50.0, 75.0).tone(dark ? 75 : 40));

        return roles;
    }

    private static void pair(Map<String, Integer> roles, String name, TonalPalette palette, boolean dark,
                             int color, int colorLight, int on, int onLight,
                             int container, int containerLight, int onContainer, int onContainerLight) {
        roles.put(name, palette.tone(dark ? color : colorLight));
        roles.put("on" + capitalize(name), palette.tone(dark ? on : onLight));
        roles.put(name + "Container", palette.tone(dark ? container : containerLight));
        roles.put("on" + capitalize(name) + "Container", palette.tone(dark ? onContainer : onContainerLight));
    }

    private static String capitalize(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
