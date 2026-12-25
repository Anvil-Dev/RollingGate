package dev.anvilcraft.rg.api.client;

import org.jetbrains.annotations.Nullable;

/**
 * Utility methods for parsing and formatting ARGB hex color strings (e.g. {@code #AARRGGBB} or {@code #RRGGBB}).
 */
public final class RGColorUtil {
    private RGColorUtil() {
    }

    /**
     * Parses a hex color string ({@code #RRGGBB}, {@code #AARRGGBB}, {@code 0xRRGGBB}, or {@code 0xAARRGGBB}) into an ARGB int.
     *
     * @param text     the color string
     * @param fallback fallback ARGB value if parsing fails
     * @return parsed ARGB int
     */
    public static int parseArgb(@Nullable String text, int fallback) {
        Integer parsed = tryParseArgb(text);
        return parsed != null ? parsed : fallback;
    }

    /**
     * Attempts to parse a hex color string into an ARGB int, returning {@code null} if invalid.
     */
    public static @Nullable Integer tryParseArgb(@Nullable String text) {
        if (text == null) return null;
        String s = text.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        } else if (s.startsWith("0x") || s.startsWith("0X")) {
            s = s.substring(2);
        } else {
            return null;
        }
        if (s.length() != 6 && s.length() != 8) {
            return null;
        }
        try {
            long val = Long.parseLong(s, 16);
            if (s.length() == 6) {
                return (int) (0xFF000000L | val);
            }
            return (int) val;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Formats an ARGB integer as {@code #AARRGGBB}.
     */
    public static String formatArgb(int argb) {
        return String.format("#%08X", argb);
    }

    /**
     * Formats an RGB integer as {@code #RRGGBB}.
     */
    public static String formatRgb(int rgb) {
        return String.format("#%06X", rgb & 0xFFFFFF);
    }

    public static int withAlpha(int argb, float alpha) {
        int a = Math.clamp(Math.round(alpha * 255.0F), 0, 255);
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
