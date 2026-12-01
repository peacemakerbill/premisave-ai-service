package com.premisave.ai.files;

import java.util.Locale;

/** Draws a chart as SVG text. Widths come from the Helvetica tables, which match the Helvetica, Arial or sans-serif the viewer picks. */
final class SvgCanvas implements Canvas {

    private final StringBuilder sb = new StringBuilder();
    private final double w;
    private final double h;

    SvgCanvas(double w, double h) {
        this.w = w;
        this.h = h;
    }

    @Override
    public double textWidth(String s, double size, boolean bold) {
        return Fonts.width(bold ? Fonts.BOLD : Fonts.REGULAR, s, size);
    }

    private static String n(double v) {
        return String.format(Locale.ROOT, "%.2f", v).replaceAll("\\.?0+$", "");
    }

    private static String c(int rgb) {
        return String.format("#%06x", rgb & 0xffffff);
    }

    @Override
    public void background(int rgb) {
        sb.append("<rect width=\"100%\" height=\"100%\" fill=\"").append(c(rgb)).append("\"/>");
    }

    @Override
    public void rect(double x, double y, double rw, double rh, int rgb, double alpha, double radius) {
        sb.append("<rect x=\"").append(n(x)).append("\" y=\"").append(n(y)).append("\" width=\"").append(n(rw)).append("\" height=\"").append(n(rh))
                .append("\" rx=\"").append(n(radius)).append("\" fill=\"").append(c(rgb)).append("\"");
        if (alpha < 1) {
            sb.append(" fill-opacity=\"").append(n(alpha)).append('"');
        }
        sb.append("/>");
    }

    @Override
    public void line(double x1, double y1, double x2, double y2, int rgb, double width) {
        sb.append("<line x1=\"").append(n(x1)).append("\" y1=\"").append(n(y1)).append("\" x2=\"").append(n(x2)).append("\" y2=\"").append(n(y2))
                .append("\" stroke=\"").append(c(rgb)).append("\" stroke-width=\"").append(n(width)).append("\"/>");
    }

    @Override
    public void path(double[] xs, double[] ys, boolean close, int rgb, double alpha, double strokeWidth) {
        if (xs.length == 0) {
            return;
        }
        StringBuilder d = new StringBuilder();
        for (int i = 0; i < xs.length; i++) {
            d.append(i == 0 ? "M" : "L").append(n(xs[i])).append(' ').append(n(ys[i]));
        }
        if (close) {
            d.append('Z');
        }
        sb.append("<path d=\"").append(d).append("\" fill=\"").append(close ? c(rgb) : "none").append('"');
        if (close && alpha < 1) {
            sb.append(" fill-opacity=\"").append(n(alpha)).append('"');
        }
        if (strokeWidth > 0) {
            sb.append(" stroke=\"").append(c(rgb)).append("\" stroke-width=\"").append(n(strokeWidth)).append("\" stroke-linejoin=\"round\" stroke-linecap=\"round\"");
        }
        sb.append("/>");
    }

    @Override
    public void wedge(double cx, double cy, double outer, double inner, double from, double to, int rgb, int gapRgb) {
        if (to - from >= 2 * Math.PI - 1e-6) {
            double mid = from + Math.PI;
            wedge(cx, cy, outer, inner, from, mid, rgb, gapRgb);
            wedge(cx, cy, outer, inner, mid, to, rgb, gapRgb);
            return;
        }
        double ox0 = cx + outer * Math.sin(from);
        double oy0 = cy - outer * Math.cos(from);
        double ox1 = cx + outer * Math.sin(to);
        double oy1 = cy - outer * Math.cos(to);
        int large = to - from > Math.PI ? 1 : 0;
        StringBuilder d = new StringBuilder();
        d.append("M").append(n(ox0)).append(' ').append(n(oy0)).append(" A").append(n(outer)).append(' ').append(n(outer)).append(" 0 ").append(large)
                .append(" 1 ").append(n(ox1)).append(' ').append(n(oy1));
        if (inner > 0) {
            double ix1 = cx + inner * Math.sin(to);
            double iy1 = cy - inner * Math.cos(to);
            double ix0 = cx + inner * Math.sin(from);
            double iy0 = cy - inner * Math.cos(from);
            d.append(" L").append(n(ix1)).append(' ').append(n(iy1)).append(" A").append(n(inner)).append(' ').append(n(inner)).append(" 0 ").append(large)
                    .append(" 0 ").append(n(ix0)).append(' ').append(n(iy0)).append('Z');
        } else {
            d.append(" L").append(n(cx)).append(' ').append(n(cy)).append('Z');
        }
        sb.append("<path d=\"").append(d).append("\" fill=\"").append(c(rgb)).append("\" stroke=\"").append(c(gapRgb))
                .append("\" stroke-width=\"2\" stroke-linejoin=\"round\"/>");
    }

    @Override
    public void circle(double cx, double cy, double r, int rgb, int ringRgb) {
        sb.append("<circle cx=\"").append(n(cx)).append("\" cy=\"").append(n(cy)).append("\" r=\"").append(n(r)).append("\" fill=\"").append(c(rgb))
                .append("\" stroke=\"").append(c(ringRgb)).append("\" stroke-width=\"2\"/>");
    }

    @Override
    public void text(String s, double x, double y, double size, boolean bold, int rgb, int anchor) {
        sb.append("<text x=\"").append(n(x)).append("\" y=\"").append(n(y)).append("\" font-size=\"").append(n(size)).append('"')
                .append(bold ? " font-weight=\"700\"" : "").append(" fill=\"").append(c(rgb)).append('"')
                .append(anchor == MIDDLE ? " text-anchor=\"middle\"" : anchor == END ? " text-anchor=\"end\"" : "").append('>')
                .append(Xml.esc(s)).append("</text>");
    }

    String finish(String title) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + n(w) + " " + n(h) + "\" width=\"" + n(w)
                + "\" height=\"" + n(h) + "\" font-family=\"Helvetica, Arial, sans-serif\" role=\"img\" aria-label=\"" + Xml.esc(title) + "\"><title>"
                + Xml.esc(title) + "</title>" + sb + "</svg>\n";
    }
}
