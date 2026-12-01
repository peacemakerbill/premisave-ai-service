package com.premisave.ai.files;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Draws a chart from a small JSON spec, as an SVG or a PNG. Bars (grouped, stacked, horizontal), lines, areas, pies and donuts.
 *
 * <pre>{"type":"bar","title":"Rent by month","unit":"KES","x":["Jan","Feb"],"series":[{"name":"Rent","values":[120,150]}]}</pre>
 */
final class Charts {

    static final int MAX_SERIES = 8;
    static final int MAX_POINTS = 200;

    /** Fixed order, the same for every chart, so a series keeps its colour. */
    private static final int[] PALETTE = {0x257de0, 0xf47230, 0x00b894, 0xf2a600, 0xee7fac, 0x008a17, 0x6a4ce2, 0xec4647};
    private static final int INK = 0x191919;
    private static final int MUTED = 0x666666;
    private static final int GRID = 0xe8e8e8;
    private static final int AXIS = 0xbdbdbd;
    private static final int OTHER = 0x9e9e9e;
    private static final int SURFACE = 0xffffff;

    record Series(String name, double[] values) {
    }

    record Spec(String type, String title, String subtitle, String unit, List<String> labels, List<Series> series, boolean stacked, boolean horizontal,
                boolean donut, int width, int height) {
    }

    private Charts() {
    }

    static String svg(String json) {
        Spec s = parse(json);
        SvgCanvas c = new SvgCanvas(s.width(), s.height());
        draw(s, c);
        return c.finish(s.title().isBlank() ? "Chart" : s.title());
    }

    static byte[] png(String json) {
        Spec s = parse(json);
        PngCanvas c = new PngCanvas(s.width(), s.height());
        draw(s, c);
        return c.finish();
    }

    // ---- spec ---------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    static Spec parse(String json) {
        Object root = Json.parse(json);
        if (!(root instanceof Map<?, ?> m)) {
            throw new IllegalArgumentException("The chart spec must be a JSON object.");
        }
        Map<String, Object> o = (Map<String, Object>) m;
        String type = str(o.get("type"), "bar").toLowerCase(Locale.ROOT).strip();
        boolean horizontal = bool(o.get("horizontal")) || type.equals("hbar") || type.equals("barh");
        boolean donut = type.equals("donut") || bool(o.get("donut"));
        switch (type) {
            case "column", "hbar", "barh" -> type = "bar";
            case "donut" -> type = "pie";
            default -> {
            }
        }
        if (!List.of("bar", "line", "area", "pie").contains(type)) {
            throw new IllegalArgumentException("Chart type \"" + type + "\" is not supported. Use bar, line, area, pie or donut.");
        }
        Object lx = o.containsKey("x") ? o.get("x") : o.containsKey("labels") ? o.get("labels") : o.get("categories");
        List<String> labels = new ArrayList<>();
        if (lx instanceof List<?> items) {
            for (Object v : items) {
                labels.add(label(v));
            }
        } else {
            throw new IllegalArgumentException("The chart spec needs \"x\": a list of labels, one per bar, point or slice.");
        }
        List<Series> series = new ArrayList<>();
        Object ls = o.get("series");
        if (ls instanceof List<?> entries) {
            int k = 1;
            for (Object e : entries) {
                String name = "Series " + k++;
                Object vals = e;
                if (e instanceof Map<?, ?> em) {
                    Map<String, Object> sm = (Map<String, Object>) em;
                    name = str(sm.get("name"), name);
                    vals = sm.containsKey("values") ? sm.get("values") : sm.get("data");
                }
                series.add(new Series(clip(name, 60), numbers(vals, name, labels.size())));
            }
        } else if (o.get("values") instanceof List<?>) {
            series.add(new Series(clip(str(o.get("name"), "Value"), 60), numbers(o.get("values"), "values", labels.size())));
        }
        if (series.isEmpty()) {
            throw new IllegalArgumentException("The chart spec needs \"series\": [{\"name\":\"...\",\"values\":[...]}].");
        }
        if (series.size() > MAX_SERIES) {
            throw new IllegalArgumentException("A chart can show at most " + MAX_SERIES + " series; fold the smallest into \"Other\" or make two charts.");
        }
        if (labels.isEmpty() || labels.size() > MAX_POINTS) {
            throw new IllegalArgumentException("A chart needs between 1 and " + MAX_POINTS + " labels.");
        }
        for (Series s : series) {
            if (s.values().length != labels.size()) {
                throw new IllegalArgumentException("Series \"" + s.name() + "\" has " + s.values().length + " values but there are " + labels.size()
                        + " labels. They must match.");
            }
        }
        if (type.equals("pie")) {
            for (double v : series.get(0).values()) {
                if (v < 0) {
                    throw new IllegalArgumentException("A pie or donut cannot show negative values. Use a bar chart.");
                }
            }
        }
        int w = clamp(o.get("width"), 320, 1600, type.equals("pie") ? 760 : 900);
        int h = clamp(o.get("height"), 240, 1200, 520);
        String unit = str(o.get("unit"), str(o.get("yLabel"), ""));
        return new Spec(type, clip(str(o.get("title"), ""), 120), clip(str(o.get("subtitle"), ""), 160), clip(unit, 24), labels, series,
                bool(o.get("stacked")), horizontal, donut, w, h);
    }

    private static String str(Object v, String def) {
        return v instanceof String s && !s.isBlank() ? s.strip() : def;
    }

    private static boolean bool(Object v) {
        return Boolean.TRUE.equals(v);
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private static String label(Object v) {
        if (v instanceof Double d) {
            return d == Math.rint(d) ? Long.toString(d.longValue()) : d.toString();
        }
        return v == null ? "" : clip(v.toString().strip(), 80);
    }

    private static int clamp(Object v, int lo, int hi, int def) {
        return v instanceof Double d ? (int) Math.max(lo, Math.min(hi, d)) : def;
    }

    private static double[] numbers(Object v, String name, int expected) {
        if (!(v instanceof List<?> l)) {
            throw new IllegalArgumentException("Series \"" + name + "\" needs \"values\": a list of numbers.");
        }
        double[] out = new double[l.size()];
        for (int i = 0; i < out.length; i++) {
            Object e = l.get(i);
            double d;
            if (e instanceof Double x) {
                d = x;
            } else if (e instanceof String s) {
                try {
                    d = Double.parseDouble(s.strip().replace(",", ""));
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Series \"" + name + "\" has a value that is not a number: \"" + clip(s, 20) + "\".");
                }
            } else if (e == null) {
                d = 0;
            } else {
                throw new IllegalArgumentException("Series \"" + name + "\" has a value that is not a number.");
            }
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw new IllegalArgumentException("Series \"" + name + "\" has a value that is not a finite number.");
            }
            out[i] = d;
        }
        return out;
    }

    // ---- drawing ------------------------------------------------------------------------------------------------------------

    private static void draw(Spec s, Canvas c) {
        double w = s.width();
        c.background(SURFACE);
        double y = 22;
        if (!s.title().isBlank()) {
            c.text(fit(c, s.title(), 20, true, w - 44), 20, y + 16, 20, true, INK, Canvas.START);
            y += 28;
        }
        if (!s.subtitle().isBlank()) {
            c.text(fit(c, s.subtitle(), 12.5, false, w - 44), 20, y + 10, 12.5, false, MUTED, Canvas.START);
            y += 20;
        }
        y += 8;
        if (s.type().equals("pie")) {
            pie(s, c, y);
            return;
        }
        if (s.series().size() >= 2) {
            List<String> names = new ArrayList<>();
            int[] colors = new int[s.series().size()];
            for (int i = 0; i < colors.length; i++) {
                names.add(s.series().get(i).name());
                colors[i] = PALETTE[i];
            }
            y += legend(c, names, colors, 20, y, w - 44) + 6;
        }
        if (s.type().equals("bar") && s.horizontal()) {
            horizontalBars(s, c, y);
        } else {
            cartesian(s, c, y);
        }
    }

    private static double legend(Canvas c, List<String> names, int[] colors, double x, double y, double maxW) {
        double cx = x;
        double rowTop = y;
        for (int i = 0; i < names.size(); i++) {
            String n = fit(c, names.get(i), 12.5, false, Math.min(240, maxW - 24));
            double width = 16 + c.textWidth(n, 12.5, false) + 20;
            if (cx + width > x + maxW && cx > x) {
                cx = x;
                rowTop += 22;
            }
            c.rect(cx, rowTop + 3, 10, 10, colors[i], 1, 2);
            c.text(n, cx + 16, rowTop + 12.5, 12.5, false, INK, Canvas.START);
            cx += width;
        }
        return rowTop - y + 22;
    }

    private static String fit(Canvas c, String s, double size, boolean bold, double maxW) {
        if (c.textWidth(s, size, bold) <= maxW) {
            return s;
        }
        String t = s;
        while (t.length() > 1 && c.textWidth(t + "…", size, bold) > maxW) {
            t = t.substring(0, t.length() - 1);
        }
        return t.stripTrailing() + "…";
    }

    private static double niceStep(double raw) {
        if (raw <= 0 || Double.isNaN(raw)) {
            return 1;
        }
        double exp = Math.floor(Math.log10(raw));
        double f = raw / Math.pow(10, exp);
        double nf = f <= 1 ? 1 : f <= 2 ? 2 : f <= 2.5 ? 2.5 : f <= 5 ? 5 : 10;
        return nf * Math.pow(10, exp);
    }

    /** An axis label. When the axis reaches millions every label is short (500K, 1M, 1.5M), so they read as one scale. */
    private static String tick(double v, double step, double maxAbs) {
        double a = Math.abs(v);
        if (maxAbs >= 1e9) {
            return a == 0 ? "0" : trim(v / 1e9) + "B";
        }
        if (maxAbs >= 1e6) {
            return a == 0 ? "0" : a >= 1e6 ? trim(v / 1e6) + "M" : trim(v / 1e3) + "K";
        }
        int d = step >= 1 ? (step % 1 != 0 ? 1 : 0) : Math.min(4, (int) Math.ceil(-Math.log10(step) - 1e-9));
        return new DecimalFormat("#,##0" + (d > 0 ? "." + "0".repeat(d) : ""), DecimalFormatSymbols.getInstance(Locale.ROOT)).format(v + 0.0);
    }

    private static String trim(double v) {
        return new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(v);
    }

    static String value(double v) {
        double a = Math.abs(v);
        if (a >= 1e9) {
            return trim(v / 1e9) + "B";
        }
        if (a >= 1e6) {
            return trim(v / 1e6) + "M";
        }
        return new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(v + 0.0);
    }

    /** The scale shared by both bar directions: the lowest and highest tick and the step between them. */
    private record Scale(double lo, double hi, double step, int count) {
        double at(int k) {
            return Math.round((lo + k * step) * 1e9) / 1e9;
        }

        String label(int k) {
            return tick(at(k), step, Math.max(Math.abs(lo), Math.abs(hi)));
        }
    }

    private static Scale scale(Spec s) {
        boolean bar = s.type().equals("bar");
        boolean area = s.type().equals("area");
        double hi = -Double.MAX_VALUE;
        double lo = Double.MAX_VALUE;
        int n = s.labels().size();
        if (s.stacked() && (bar || area)) {
            for (int i = 0; i < n; i++) {
                double pos = 0;
                double neg = 0;
                for (Series se : s.series()) {
                    if (se.values()[i] >= 0) {
                        pos += se.values()[i];
                    } else {
                        neg += se.values()[i];
                    }
                }
                hi = Math.max(hi, pos);
                lo = Math.min(lo, neg);
            }
        } else {
            for (Series se : s.series()) {
                for (double v : se.values()) {
                    hi = Math.max(hi, v);
                    lo = Math.min(lo, v);
                }
            }
        }
        if (bar || area) {
            hi = Math.max(hi, 0);
            lo = Math.min(lo, 0);
        } else if (lo > 0 && lo > 0.5 * hi) {
            lo = Math.max(0, lo - (hi - lo) * 0.15);
        } else {
            lo = Math.min(lo, 0);
        }
        if (hi - lo < 1e-9) {
            hi = lo + Math.max(1, Math.abs(hi) * 0.1);
        }
        double step = niceStep((hi - lo) / 5);
        double tlo = Math.floor(lo / step + 1e-9) * step;
        double thi = Math.ceil(hi / step - 1e-9) * step;
        return new Scale(tlo, thi, step, (int) Math.round((thi - tlo) / step));
    }

    private static void cartesian(Spec s, Canvas c, double top) {
        double w = s.width();
        double h = s.height();
        int n = s.labels().size();
        boolean bar = s.type().equals("bar");
        boolean area = s.type().equals("area");
        boolean stacked = s.stacked() && (bar || area);
        Scale sc = scale(s);

        double tickW = 0;
        for (int k = 0; k <= sc.count(); k++) {
            tickW = Math.max(tickW, c.textWidth(sc.label(k), 11.5, false));
        }
        double plotL = 20 + tickW + 10;
        double plotR = w - 24;
        double plotT = top + (s.unit().isBlank() ? 8 : 26);
        double plotB = h - 36;
        double plotH = Math.max(40, plotB - plotT);
        double plotW = plotR - plotL;
        double slot = plotW / n;

        if (!s.unit().isBlank()) {
            c.text(s.unit(), 20, plotT - 13, 11.5, false, MUTED, Canvas.START);
        }
        for (int k = 0; k <= sc.count(); k++) {
            double v = sc.at(k);
            double yy = plotB - (v - sc.lo()) / (sc.hi() - sc.lo()) * plotH;
            c.line(plotL, yy, plotR, yy, GRID, 1);
            c.text(sc.label(k), plotL - 8, yy + 4, 11.5, false, MUTED, Canvas.END);
        }
        double zero = plotB - (0 - sc.lo()) / (sc.hi() - sc.lo()) * plotH;
        if (zero >= plotT - 0.5 && zero <= plotB + 0.5) {
            c.line(plotL, zero, plotR, zero, AXIS, 1.2);
        }

        double widest = 0;
        for (String l : s.labels()) {
            widest = Math.max(widest, c.textWidth(l, 11.5, false));
        }
        int every = (int) Math.max(1, Math.ceil((widest + 10) / slot));
        for (int i = 0; i < n; i += every) {
            c.text(fit(c, s.labels().get(i), 11.5, false, slot * every - 8), plotL + slot * (i + 0.5), plotB + 20, 11.5, false, MUTED, Canvas.MIDDLE);
        }

        if (bar) {
            bars(s, c, sc, plotL, plotB, plotH, slot, stacked, zero);
        } else {
            lines(s, c, sc, plotL, plotB, plotH, slot, area, stacked, zero);
        }
    }

    /** A box with any corners rounded, drawn as one filled shape so no seams show. [r] is the corner radius. */
    private static void box(Canvas c, double x, double y, double w, double h, double r, boolean tl, boolean tr, boolean br, boolean bl, int rgb) {
        if (w <= 0 || h <= 0) {
            return;
        }
        double rr = Math.min(r, Math.min(w, h) / 2);
        List<double[]> pts = new ArrayList<>();
        corner(pts, x, y, rr, tl, 180);
        corner(pts, x + w, y, rr, tr, 270);
        corner(pts, x + w, y + h, rr, br, 0);
        corner(pts, x, y + h, rr, bl, 90);
        double[] xs = new double[pts.size()];
        double[] ys = new double[pts.size()];
        for (int i = 0; i < xs.length; i++) {
            xs[i] = pts.get(i)[0];
            ys[i] = pts.get(i)[1];
        }
        c.path(xs, ys, true, rgb, 1, 0);
    }

    /** Adds the points of one corner of a box. [startDeg] is where its arc begins, going clockwise on screen. */
    private static void corner(List<double[]> pts, double cx, double cy, double r, boolean round, int startDeg) {
        if (!round || r <= 0) {
            pts.add(new double[] {cx, cy});
            return;
        }
        double ox = startDeg == 180 || startDeg == 90 ? r : -r;
        double oy = startDeg == 180 || startDeg == 270 ? r : -r;
        double ccx = cx + ox;
        double ccy = cy + oy;
        for (int i = 0; i <= 8; i++) {
            double a = Math.toRadians(startDeg + 90.0 * i / 8);
            pts.add(new double[] {ccx + r * Math.cos(a), ccy + r * Math.sin(a)});
        }
    }

    private static double py(Scale sc, double plotB, double plotH, double v) {
        return plotB - (v - sc.lo()) / (sc.hi() - sc.lo()) * plotH;
    }

    private static void bars(Spec s, Canvas c, Scale sc, double plotL, double plotB, double plotH, double slot, boolean stacked, double zero) {
        int n = s.labels().size();
        int ns = s.series().size();
        double groupW = stacked || ns == 1 ? Math.min(slot * 0.66, 56) : Math.min(slot * 0.74, 40.0 * ns);
        double bw = stacked ? groupW : Math.max(3, (groupW - 2 * (ns - 1)) / ns);
        boolean labelled = n <= 12 && (ns == 1 || stacked);
        double widest = 0;
        for (int i = 0; i < n && labelled; i++) {
            double total = 0;
            for (Series se : s.series()) {
                total += stacked ? se.values()[i] : se.values()[0];
                if (!stacked) {
                    break;
                }
            }
            widest = Math.max(widest, c.textWidth(value(total), 11, true));
        }
        labelled = labelled && widest < slot * 0.96;
        for (int i = 0; i < n; i++) {
            double cx = plotL + slot * (i + 0.5);
            if (stacked) {
                double pos = 0;
                double neg = 0;
                int topPos = -1;
                int topNeg = -1;
                for (int k = 0; k < ns; k++) {
                    double v = s.series().get(k).values()[i];
                    if (v > 0) {
                        topPos = k;
                    } else if (v < 0) {
                        topNeg = k;
                    }
                }
                for (int k = 0; k < ns; k++) {
                    double v = s.series().get(k).values()[i];
                    if (v == 0) {
                        continue;
                    }
                    double from = v > 0 ? pos : neg;
                    double to = from + v;
                    double y0 = py(sc, plotB, plotH, from);
                    double y1 = py(sc, plotB, plotH, to);
                    double top = Math.min(y0, y1);
                    double hgt = Math.abs(y1 - y0);
                    boolean first = from == 0;
                    if (!first) {
                        if (v > 0) {
                            hgt -= 2;
                        } else {
                            top += 2;
                            hgt -= 2;
                        }
                    }
                    boolean isTop = v > 0 ? k == topPos : k == topNeg;
                    boolean up = v > 0 && isTop;
                    boolean down = v < 0 && isTop;
                    box(c, cx - bw / 2, top, bw, Math.max(1, hgt), 4, up, up, down, down, PALETTE[k]);
                    if (v > 0) {
                        pos = to;
                    } else {
                        neg = to;
                    }
                }
                if (labelled) {
                    double total = 0;
                    for (Series se : s.series()) {
                        total += se.values()[i];
                    }
                    double yy = total >= 0 ? py(sc, plotB, plotH, pos) - 6 : py(sc, plotB, plotH, neg) + 15;
                    c.text(value(total), cx, yy, 11, true, INK, Canvas.MIDDLE);
                }
            } else {
                double left = cx - groupW / 2;
                for (int k = 0; k < ns; k++) {
                    double v = s.series().get(k).values()[i];
                    double y1 = py(sc, plotB, plotH, v);
                    double top = Math.min(zero, y1);
                    double hgt = Math.max(v == 0 ? 0 : 1, Math.abs(zero - y1));
                    double bx = left + k * (bw + 2);
                    box(c, bx, top, bw, hgt, 4, v > 0, v > 0, v < 0, v < 0, PALETTE[k]);
                    if (labelled) {
                        c.text(value(v), bx + bw / 2, v >= 0 ? top - 6 : top + hgt + 15, 11, true, INK, Canvas.MIDDLE);
                    }
                }
            }
        }
    }

    private static void lines(Spec s, Canvas c, Scale sc, double plotL, double plotB, double plotH, double slot, boolean area, boolean stacked, double zero) {
        int n = s.labels().size();
        int ns = s.series().size();
        double[] xs = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = plotL + slot * (i + 0.5);
        }
        double[] base = new double[n];
        double base0 = Math.max(Math.min(zero, plotB), plotB - plotH);
        for (int k = 0; k < ns; k++) {
            double[] ys = new double[n];
            double[] lower = new double[n];
            for (int i = 0; i < n; i++) {
                double v = s.series().get(k).values()[i];
                double top = stacked ? base[i] + v : v;
                ys[i] = py(sc, plotB, plotH, top);
                lower[i] = stacked && k > 0 ? py(sc, plotB, plotH, base[i]) : base0;
                if (stacked) {
                    base[i] = top;
                }
            }
            int color = PALETTE[k];
            if (area) {
                double[] px = new double[n * 2];
                double[] pyy = new double[n * 2];
                for (int i = 0; i < n; i++) {
                    px[i] = xs[i];
                    pyy[i] = ys[i];
                    px[n * 2 - 1 - i] = xs[i];
                    pyy[n * 2 - 1 - i] = lower[i];
                }
                c.path(px, pyy, true, color, stacked ? 0.88 : 0.16, 0);
            }
            c.path(xs, ys, false, color, 1, 2.5);
            if (n <= 30 || n == 1) {
                for (int i = 0; i < n; i++) {
                    c.circle(xs[i], ys[i], 3.5, color, SURFACE);
                }
            }
        }
    }

    private static void horizontalBars(Spec s, Canvas c, double top) {
        double w = s.width();
        double h = s.height();
        int n = s.labels().size();
        int ns = s.series().size();
        boolean stacked = s.stacked();
        Scale sc = scale(s);
        double labelW = 0;
        for (String l : s.labels()) {
            labelW = Math.max(labelW, c.textWidth(l, 12, false));
        }
        labelW = Math.min(labelW, w * 0.32);
        double plotL = 20 + labelW + 12;
        double plotR = w - 24 - (ns == 1 || stacked ? 46 : 8);
        double plotT = top + (s.unit().isBlank() ? 4 : 26);
        double plotB = h - 34;
        double plotW = plotR - plotL;
        double slot = Math.max(8, (plotB - plotT) / n);
        if (!s.unit().isBlank()) {
            c.text(s.unit(), plotL, plotT - 13, 11.5, false, MUTED, Canvas.START);
        }
        for (int k = 0; k <= sc.count(); k++) {
            double v = sc.at(k);
            double xx = plotL + (v - sc.lo()) / (sc.hi() - sc.lo()) * plotW;
            c.line(xx, plotT, xx, plotB, GRID, 1);
            c.text(sc.label(k), xx, plotB + 18, 11.5, false, MUTED, Canvas.MIDDLE);
        }
        double zero = plotL + (0 - sc.lo()) / (sc.hi() - sc.lo()) * plotW;
        c.line(zero, plotT, zero, plotB, AXIS, 1.2);
        double thick = stacked || ns == 1 ? Math.min(slot * 0.64, 28) : Math.min(slot * 0.74, 22.0 * ns);
        double bh = stacked ? thick : Math.max(3, (thick - 2 * (ns - 1)) / ns);
        boolean labelled = n <= 24 && (ns == 1 || stacked);
        for (int i = 0; i < n; i++) {
            double cy = plotT + slot * (i + 0.5);
            c.text(fit(c, s.labels().get(i), 12, false, labelW), plotL - 10, cy + 4, 12, false, INK, Canvas.END);
            double pos = 0;
            double neg = 0;
            int lastPos = -1;
            int lastNeg = -1;
            for (int k = 0; k < ns; k++) {
                double v = s.series().get(k).values()[i];
                if (v > 0) {
                    lastPos = k;
                } else if (v < 0) {
                    lastNeg = k;
                }
            }
            for (int k = 0; k < ns; k++) {
                double v = s.series().get(k).values()[i];
                double from = stacked ? (v >= 0 ? pos : neg) : 0;
                double to = from + v;
                double x0 = plotL + (from - sc.lo()) / (sc.hi() - sc.lo()) * plotW;
                double x1 = plotL + (to - sc.lo()) / (sc.hi() - sc.lo()) * plotW;
                double left = Math.min(x0, x1);
                double len = Math.abs(x1 - x0);
                if (stacked && from != 0) {
                    if (v > 0) {
                        left += 2;
                    }
                    len -= 2;
                }
                double by = stacked ? cy - bh / 2 : cy - thick / 2 + k * (bh + 2);
                if (v != 0) {
                    boolean isEnd = !stacked || (v > 0 ? k == lastPos : k == lastNeg);
                    box(c, left, by, Math.max(1, len), bh, 4, isEnd && v < 0, isEnd && v > 0, isEnd && v > 0, isEnd && v < 0, PALETTE[k]);
                }
                if (stacked) {
                    if (v >= 0) {
                        pos = to;
                    } else {
                        neg = to;
                    }
                } else if (labelled || ns == 1) {
                    double tx = v >= 0 ? left + len + 6 : left - 6;
                    c.text(value(v), tx, by + bh / 2 + 4, 11, true, INK, v >= 0 ? Canvas.START : Canvas.END);
                }
            }
            if (stacked && labelled) {
                double total = 0;
                for (Series se : s.series()) {
                    total += se.values()[i];
                }
                double endX = plotL + ((total >= 0 ? pos : neg) - sc.lo()) / (sc.hi() - sc.lo()) * plotW;
                c.text(value(total), total >= 0 ? endX + 6 : endX - 6, cy + 4, 11, true, INK, total >= 0 ? Canvas.START : Canvas.END);
            }
        }
    }

    private static void pie(Spec s, Canvas c, double top) {
        double w = s.width();
        double h = s.height();
        double[] raw = s.series().get(0).values();
        List<String> names = new ArrayList<>();
        List<Double> vals = new ArrayList<>();
        double other = 0;
        double total = 0;
        for (double v : raw) {
            total += v;
        }
        if (total <= 0) {
            throw new IllegalArgumentException("The pie values add up to zero, so there is nothing to draw.");
        }
        for (int i = 0; i < raw.length; i++) {
            if (i < MAX_SERIES - 1 || raw.length == MAX_SERIES) {
                names.add(s.labels().get(i));
                vals.add(raw[i]);
            } else {
                other += raw[i];
            }
        }
        if (raw.length > MAX_SERIES) {
            names.add("Other");
            vals.add(other);
        }
        int count = names.size();
        double availH = h - top - 24;
        double r = Math.max(60, Math.min(availH / 2, Math.min(w * 0.27, 210)));
        double cx = 24 + r;
        double cy = top + availH / 2 + 4;
        double angle = 0;
        double inner = s.donut() ? r * 0.6 : 0;
        for (int i = 0; i < count; i++) {
            double sweep = vals.get(i) / total * 2 * Math.PI;
            if (sweep > 1e-6) {
                c.wedge(cx, cy, r, inner, angle, angle + sweep, i < count - 1 || raw.length <= MAX_SERIES ? PALETTE[i] : OTHER, SURFACE);
            }
            angle += sweep;
        }
        if (s.donut()) {
            c.text(value(total), cx, cy + 4, 22, true, INK, Canvas.MIDDLE);
            c.text("Total", cx, cy + 22, 12, false, MUTED, Canvas.MIDDLE);
        }
        double lx = cx + r + 44;
        double rowH = 26;
        double ly = cy - count * rowH / 2;
        double right = w - 24;
        for (int i = 0; i < count; i++) {
            double yy = ly + i * rowH;
            int color = i < count - 1 || raw.length <= MAX_SERIES ? PALETTE[i] : OTHER;
            String pct = (vals.get(i) / total * 100 >= 0.1 || vals.get(i) == 0 ? trim(Math.round(vals.get(i) / total * 1000) / 10.0) : "<0.1") + "%";
            String val = value(vals.get(i)) + (s.unit().isBlank() ? "" : " " + s.unit());
            double pctW = c.textWidth(pct, 12, false);
            double valW = c.textWidth(val, 12, true);
            c.rect(lx, yy - 9, 11, 11, color, 1, 2);
            c.text(fit(c, names.get(i), 13, false, Math.max(60, right - lx - 18 - valW - pctW - 28)), lx + 18, yy, 13, false, INK, Canvas.START);
            c.text(pct, right, yy, 12, false, MUTED, Canvas.END);
            c.text(val, right - pctW - 14, yy, 12, true, INK, Canvas.END);
        }
    }
}
