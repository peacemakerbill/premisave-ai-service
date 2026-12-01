package com.premisave.ai.files;

/** What the chart layout draws on. Coordinates are in chart units with the origin at the top left; colours are 0xRRGGBB. */
interface Canvas {

    int START = 0;
    int MIDDLE = 1;
    int END = 2;

    double textWidth(String s, double size, boolean bold);

    void background(int rgb);

    void rect(double x, double y, double w, double h, int rgb, double alpha, double radius);

    void line(double x1, double y1, double x2, double y2, int rgb, double width);

    /** A line through the points, or a filled shape when [close] is set. */
    void path(double[] xs, double[] ys, boolean close, int rgb, double alpha, double strokeWidth);

    /** A slice or ring segment. Angles are in radians, clockwise from twelve o'clock. [inner] 0 makes a full slice. */
    void wedge(double cx, double cy, double outer, double inner, double from, double to, int rgb, int gapRgb);

    void circle(double cx, double cy, double r, int rgb, int ringRgb);

    /** [y] is the text baseline. */
    void text(String s, double x, double y, double size, boolean bold, int rgb, int anchor);
}
