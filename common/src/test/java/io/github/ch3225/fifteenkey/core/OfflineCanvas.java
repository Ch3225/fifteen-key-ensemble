package io.github.ch3225.fifteenkey.core;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;

/** 离线画布：所有坐标是 GUI 坐标，画到 guiWidth*scale × guiHeight*scale 的不透明 ARGB 图上。 */
final class OfflineCanvas implements KeyboardCanvas {
    private static final int SUB = 256; // 亚像素定点精度，保证共享边完全一致

    private final int w;
    private final int h;
    private final int scale;
    private final BufferedImage image;
    private final int[] data;

    OfflineCanvas(int guiWidth, int guiHeight, int scale) {
        this.w = guiWidth * scale;
        this.h = guiHeight * scale;
        this.scale = scale;
        image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        data = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        clear(0xFF000000);
    }

    void clear(int argb) {
        Arrays.fill(data, argb | 0xFF000000);
    }

    BufferedImage image() {
        return image;
    }

    void save(String path) {
        try {
            ImageIO.write(image, "png", new File(path));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void blend(int i, double a, double r, double g, double b, boolean additive) {
        if (a <= 0) {
            return;
        }
        int d = data[i];
        double k = Math.min(a, 255) / 255;
        int dr = d >> 16 & 255;
        int dg = d >> 8 & 255;
        int db = d & 255;
        double keep = additive ? 1 : 1 - k;
        int nr = Math.max(0, Math.min(255, (int) (dr * keep + r * k + 0.5)));
        int ng = Math.max(0, Math.min(255, (int) (dg * keep + g * k + 0.5)));
        int nb = Math.max(0, Math.min(255, (int) (db * keep + b * k + 0.5)));
        data[i] = 0xFF000000 | nr << 16 | ng << 8 | nb;
    }

    @Override
    public void triangles(float[] xy, int[] argb, int vertices, boolean additive) {
        for (int v = 0; v + 2 < vertices; v += 3) {
            triangle(xy, argb, v, additive);
        }
    }

    private void triangle(float[] xy, int[] argb, int v, boolean additive) {
        long ax = Math.round((double) xy[v * 2] * scale * SUB);
        long ay = Math.round((double) xy[v * 2 + 1] * scale * SUB);
        long bx = Math.round((double) xy[v * 2 + 2] * scale * SUB);
        long by = Math.round((double) xy[v * 2 + 3] * scale * SUB);
        long cx = Math.round((double) xy[v * 2 + 4] * scale * SUB);
        long cy = Math.round((double) xy[v * 2 + 5] * scale * SUB);
        int ca = argb[v];
        int cb = argb[v + 1];
        int cc = argb[v + 2];
        long area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
        if (area == 0 || ((ca | cb | cc) >>> 24) == 0) {
            return;
        }
        if (area < 0) { // 统一成同一个绕向
            long t = bx;
            bx = cx;
            cx = t;
            t = by;
            by = cy;
            cy = t;
            int c = cb;
            cb = cc;
            cc = c;
            area = -area;
        }
        int x0 = (int) Math.max(0, Math.floorDiv(Math.min(ax, Math.min(bx, cx)), SUB));
        int x1 = (int) Math.min(w - 1, Math.floorDiv(Math.max(ax, Math.max(bx, cx)), SUB));
        int y0 = (int) Math.max(0, Math.floorDiv(Math.min(ay, Math.min(by, cy)), SUB));
        int y1 = (int) Math.min(h - 1, Math.floorDiv(Math.max(ay, Math.max(by, cy)), SUB));
        if (x0 > x1 || y0 > y1) {
            return;
        }
        // 边 0 = b→c（对着 a），边 1 = c→a，边 2 = a→b
        long px = x0 * (long) SUB + SUB / 2;
        long py = y0 * (long) SUB + SUB / 2;
        long row0 = (cx - bx) * (py - by) - (cy - by) * (px - bx);
        long row1 = (ax - cx) * (py - cy) - (ay - cy) * (px - cx);
        long row2 = (bx - ax) * (py - ay) - (by - ay) * (px - ax);
        long sx0 = -(cy - by) * SUB, sy0 = (cx - bx) * SUB;
        long sx1 = -(ay - cy) * SUB, sy1 = (ax - cx) * SUB;
        long sx2 = -(by - ay) * SUB, sy2 = (bx - ax) * SUB;
        // top-left 规则：正好落在边上的像素只归一个三角形
        long min0 = topLeft(cx - bx, cy - by) ? 0 : 1;
        long min1 = topLeft(ax - cx, ay - cy) ? 0 : 1;
        long min2 = topLeft(bx - ax, by - ay) ? 0 : 1;
        double inv = 1.0 / area;
        for (int y = y0; y <= y1; y++, row0 += sy0, row1 += sy1, row2 += sy2) {
            long e0 = row0, e1 = row1, e2 = row2;
            for (int x = x0, i = y * w + x0; x <= x1; x++, i++, e0 += sx0, e1 += sx1, e2 += sx2) {
                if (e0 < min0 || e1 < min1 || e2 < min2) {
                    continue;
                }
                double u = e0 * inv, s = e1 * inv, t = e2 * inv;
                blend(i, u * (ca >>> 24) + s * (cb >>> 24) + t * (cc >>> 24),
                        u * (ca >> 16 & 255) + s * (cb >> 16 & 255) + t * (cc >> 16 & 255),
                        u * (ca >> 8 & 255) + s * (cb >> 8 & 255) + t * (cc >> 8 & 255),
                        u * (ca & 255) + s * (cb & 255) + t * (cc & 255), additive);
            }
        }
    }

    /** y 向下、area > 0 时：水平且向右的是上边，向上走的是左边。 */
    private static boolean topLeft(long dx, long dy) {
        return dy < 0 || dy == 0 && dx > 0;
    }

    @Override
    public float pixel() {
        return 1f / scale;
    }

    @Override
    public void fill(int x1, int y1, int x2, int y2, int argb) {
        fillSmooth(x1, y1, x2, y2, argb);
    }

    @Override
    public void fillSmooth(float x1, float y1, float x2, float y2, int argb) {
        int left = Math.max(0, Math.round(Math.min(x1, x2) * scale));
        int right = Math.min(w, Math.round(Math.max(x1, x2) * scale));
        int top = Math.max(0, Math.round(Math.min(y1, y2) * scale));
        int bottom = Math.min(h, Math.round(Math.max(y1, y2) * scale));
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                blend(y * w + x, argb >>> 24, argb >> 16 & 255, argb >> 8 & 255, argb & 255, false);
            }
        }
    }

    private Font font() {
        return new Font(Font.SANS_SERIF, Font.PLAIN, 9 * scale);
    }

    @Override
    public void text(String text, int x, int y, int argb) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(font());
        g.setColor(new Color(argb, true));
        g.drawString(text, x * scale, (y + 7) * scale);
        g.dispose();
    }

    @Override
    public int textWidth(String text) {
        Graphics2D g = image.createGraphics();
        int px = g.getFontMetrics(font()).stringWidth(text);
        g.dispose();
        return (px + scale - 1) / scale;
    }

    @Override
    public void texture(String path, int x, int y, int width, int height, float alpha) {
    }

    @Override
    public void textureRotated(String path, float x, float y, float width, float height, float degrees, float alpha) {
    }

    @Override
    public String translate(String key) {
        return key;
    }
}
