package com.premisave.ai.files;

import java.nio.charset.Charset;

/**
 * Widths of the standard PDF fonts Helvetica and Courier, so text can be wrapped without a font file. Text is written in Windows 1252
 * (WinAnsi), which holds every letter English and Swahili need plus common punctuation. A few symbols outside it are swapped for
 * plain ones and anything else becomes a question mark.
 */
final class Fonts {

    static final int REGULAR = 0, BOLD = 1, ITALIC = 2, BOLD_ITALIC = 3, MONO = 4;
    private static final Charset CP1252 = Charset.forName("windows-1252");

    private static final int[] HELVETICA = {
           0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,
           0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,
         278,  278,  355,  556,  556,  889,  667,  191,  333,  333,  389,  584,  278,  333,  278,  278,
         556,  556,  556,  556,  556,  556,  556,  556,  556,  556,  278,  278,  584,  584,  584,  556,
        1015,  667,  667,  722,  722,  667,  611,  778,  722,  278,  500,  667,  556,  833,  722,  778,
         667,  778,  722,  667,  611,  722,  667,  944,  667,  667,  611,  278,  278,  278,  469,  556,
         333,  556,  556,  500,  556,  556,  278,  556,  556,  222,  222,  500,  222,  833,  556,  556,
         556,  556,  333,  500,  278,  556,  500,  722,  500,  500,  500,  334,  260,  334,  584,  761,
         556,    0,  222,  556,  333, 1000,  556,  556,  333, 1000,  667,  333, 1000,    0,  611,    0,
           0,  222,  222,  333,  333,  350,  556, 1000,  333, 1000,  500,  333,  944,    0,  500,  667,
         278,  333,  556,  556,  556,  556,  260,  556,  333,  737,  370,  556,  584,  333,  737,  333,
         400,  584,  333,  333,  333,  556,  537,  278,  333,  333,  365,  556,  834,  834,  834,  611,
         667,  667,  667,  667,  667,  667, 1000,  722,  667,  667,  667,  667,  278,  278,  278,  278,
         722,  722,  778,  778,  778,  778,  778,  584,  778,  722,  722,  722,  722,  667,  667,  611,
         556,  556,  556,  556,  556,  556,  889,  500,  556,  556,  556,  556,  278,  278,  278,  278,
         556,  556,  556,  556,  556,  556,  556,  584,  611,  556,  556,  556,  556,  500,  556,  500
    };

    private static final int[] HELVETICA_BOLD = {
           0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,
           0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,    0,
         278,  333,  474,  556,  556,  889,  722,  238,  333,  333,  389,  584,  278,  333,  278,  278,
         556,  556,  556,  556,  556,  556,  556,  556,  556,  556,  333,  333,  584,  584,  584,  611,
         975,  722,  722,  722,  722,  667,  611,  778,  722,  278,  556,  722,  611,  833,  722,  778,
         667,  778,  722,  667,  611,  722,  667,  944,  667,  667,  611,  333,  278,  333,  584,  556,
         333,  556,  611,  556,  611,  556,  333,  611,  611,  278,  278,  556,  278,  889,  611,  611,
         611,  611,  389,  556,  333,  611,  556,  778,  556,  556,  500,  389,  280,  389,  584,  761,
         556,    0,  278,  556,  500, 1000,  556,  556,  333, 1000,  667,  333, 1000,    0,  611,    0,
           0,  278,  278,  500,  500,  350,  556, 1000,  333, 1000,  556,  333,  944,    0,  500,  667,
         278,  333,  556,  556,  556,  556,  280,  556,  333,  737,  370,  556,  584,  333,  737,  333,
         400,  584,  333,  333,  333,  611,  556,  278,  333,  333,  365,  556,  834,  834,  834,  611,
         722,  722,  722,  722,  722,  722, 1000,  722,  667,  667,  667,  667,  278,  278,  278,  278,
         722,  722,  778,  778,  778,  778,  778,  584,  778,  722,  722,  722,  722,  667,  667,  611,
         556,  556,  556,  556,  556,  556,  889,  556,  556,  556,  556,  556,  278,  278,  278,  278,
         611,  611,  611,  611,  611,  611,  611,  584,  611,  611,  611,  611,  611,  556,  611,  556
    };

    private Fonts() {
    }

    /** The name PDF knows the font by. */
    static String baseName(int style) {
        return switch (style) {
            case BOLD -> "Helvetica-Bold";
            case ITALIC -> "Helvetica-Oblique";
            case BOLD_ITALIC -> "Helvetica-BoldOblique";
            case MONO -> "Courier";
            default -> "Helvetica";
        };
    }

    /** Symbols outside WinAnsi that have a plain look-alike. */
    static String simplify(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\u2192' -> out.append("->");
                case '\u2190' -> out.append("<-");
                case '\u2265' -> out.append(">=");
                case '\u2264' -> out.append("<=");
                case '\u2248' -> out.append('~');
                case '\u2713', '\u2714' -> out.append('v');
                case '\u2717', '\u2718' -> out.append('x');
                case '\u00A0', '\u2007', '\u202F' -> out.append(' ');
                case '\u200B', '\uFEFF', '\u00AD' -> {
                }
                case '\t' -> out.append("    ");
                default -> {
                    if (c == '\n' || c >= ' ' && !Character.isISOControl(c)) {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    /** The bytes of [s] in WinAnsi. */
    static byte[] encode(String s) {
        return simplify(s).getBytes(CP1252);
    }

    /** Width of one WinAnsi byte, in thousandths of the font size. */
    static int width(int style, int b) {
        b &= 0xFF;
        return switch (style) {
            case MONO -> 600;
            case BOLD, BOLD_ITALIC -> HELVETICA_BOLD[b];
            default -> HELVETICA[b];
        };
    }

    /** Width of [s] at [size] points. */
    static double width(int style, String s, double size) {
        long sum = 0;
        for (byte b : encode(s)) {
            sum += width(style, b);
        }
        return sum * size / 1000.0;
    }
}
