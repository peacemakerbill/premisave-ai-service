package com.premisave.ai.files;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import javax.imageio.ImageIO;

/** Draws a chart into a PNG at twice the size, so it stays sharp on phones. Uses the JDK's own drawing, so the server needs a sans font installed. */
final class PngCanvas implements Canvas {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static final int SCALE = 2;
    private final BufferedImage image;
    private final Graphics2D g;

    PngCanvas(double w, double h) {
        image = new BufferedImage((int) Math.round(w * SCALE), (int) Math.round(h * SCALE), BufferedImage.TYPE_INT_RGB);
        g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(SCALE, SCALE);
    }

    private Font font(double size, boolean bold) {
        return new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, 1).deriveFont((float) size);
    }

    @Override
    public double textWidth(String s, double size, boolean bold) {
        FontMetrics fm = g.getFontMetrics(font(size, bold));
        return fm.getStringBounds(s, g).getWidth();
    }

    private static Color color(int rgb, double alpha) {
        return new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, (int) Math.round(Math.max(0, Math.min(1, alpha)) * 255));
    }

    @Override
    public void background(int rgb) {
        g.setColor(color(rgb, 1));
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
    }

    @Override
    public void rect(double x, double y, double w, double h, int rgb, double alpha, double radius) {
        g.setColor(color(rgb, alpha));
        if (radius > 0) {
            g.fill(new RoundRectangle2D.Double(x, y, w, h, radius * 2, radius * 2));
        } else {
            g.fill(new java.awt.geom.Rectangle2D.Double(x, y, w, h));
        }
    }

    @Override
    public void line(double x1, double y1, double x2, double y2, int rgb, double width) {
        g.setColor(color(rgb, 1));
        g.setStroke(new BasicStroke((float) width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        g.draw(new java.awt.geom.Line2D.Double(x1, y1, x2, y2));
    }

    @Override
    public void path(double[] xs, double[] ys, boolean close, int rgb, double alpha, double strokeWidth) {
        if (xs.length == 0) {
            return;
        }
        Path2D.Double p = new Path2D.Double();
        for (int i = 0; i < xs.length; i++) {
            if (i == 0) {
                p.moveTo(xs[i], ys[i]);
            } else {
                p.lineTo(xs[i], ys[i]);
            }
        }
        if (close) {
            p.closePath();
            g.setColor(color(rgb, alpha));
            g.fill(p);
        }
        if (strokeWidth > 0) {
            g.setColor(color(rgb, 1));
            g.setStroke(new BasicStroke((float) strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
        }
    }

    @Override
    public void wedge(double cx, double cy, double outer, double inner, double from, double to, int rgb, int gapRgb) {
        double startDeg = 90 - Math.toDegrees(from);
        double extent = -Math.toDegrees(to - from);
        Area shape = new Area(new Arc2D.Double(cx - outer, cy - outer, outer * 2, outer * 2, startDeg, extent, Arc2D.PIE));
        if (inner > 0) {
            shape.subtract(new Area(new Ellipse2D.Double(cx - inner, cy - inner, inner * 2, inner * 2)));
        }
        g.setColor(color(rgb, 1));
        g.fill(shape);
        g.setColor(color(gapRgb, 1));
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        g.draw(shape);
    }

    @Override
    public void circle(double cx, double cy, double r, int rgb, int ringRgb) {
        Ellipse2D.Double e = new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2);
        g.setColor(color(rgb, 1));
        g.fill(e);
        g.setColor(color(ringRgb, 1));
        g.setStroke(new BasicStroke(2f));
        g.draw(e);
    }

    @Override
    public void text(String s, double x, double y, double size, boolean bold, int rgb, int anchor) {
        Font f = font(size, bold);
        g.setFont(f);
        g.setColor(color(rgb, 1));
        double w = g.getFontMetrics(f).getStringBounds(s, g).getWidth();
        double left = anchor == MIDDLE ? x - w / 2 : anchor == END ? x - w : x;
        g.drawString(s, (float) left, (float) y);
    }

    byte[] finish() {
        g.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
