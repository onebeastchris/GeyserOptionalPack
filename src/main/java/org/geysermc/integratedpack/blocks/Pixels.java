/*
 * Copyright (c) 2025 GeyserMC. http://geysermc.org
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 *
 * @author GeyserMC
 * @link https://github.com/GeyserMC/GeyserIntegratedPack
 */

package org.geysermc.integratedpack.blocks;

import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.util.Arrays;

/**
 * The first frame of a texture.
 *
 * @param pixels the colors of the pixels as ARGB
 */
public record Pixels(int width, int height, int[] pixels) {
    static Pixels of(BufferedImage image, int height) {
        int width = image.getWidth();
        int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
        if (image.getColorModel().getColorSpace().getType() == ColorSpace.TYPE_GRAY) {
            // Java brightens gray images when it converts them, so this copies their values instead
            Raster raster = image.getRaster();
            Arrays.setAll(pixels, i -> pixels[i] & 0xFF000000 | raster.getSample(i % width, i / width, 0) * 0x010101);
        }
        return new Pixels(width, height, pixels);
    }

    int get(int x, int y) {
        return pixels[y * width + x];
    }

    public boolean isVisible() {
        return Arrays.stream(pixels).anyMatch(pixel -> pixel >>> 24 != 0);
    }

    public boolean isOpaque() {
        return Arrays.stream(pixels).allMatch(pixel -> pixel >>> 24 == 255);
    }

    public boolean isTransparent() {
        return Arrays.stream(pixels).map(pixel -> pixel >>> 24).anyMatch(alpha -> alpha > 0 && alpha < 255);
    }

    Pixels cut(int left, int top, int width, int height) {
        int[] cut = new int[width * height];
        Arrays.setAll(cut, i -> get(left + i % width, top + i / width));
        return new Pixels(width, height, cut);
    }

    /**
     * Turns the picture clockwise by 90 degrees.
     */
    Pixels turn() {
        int[] turned = new int[pixels.length];
        Arrays.setAll(turned, i -> get(i / height, height - 1 - i % height));
        return new Pixels(height, width, turned);
    }

    Pixels mirror() {
        int[] mirrored = new int[pixels.length];
        Arrays.setAll(mirrored, i -> get(width - 1 - i % width, i / width));
        return new Pixels(width, height, mirrored);
    }

    /**
     * How much the colors of another picture differ on average, from 0 to 255.
     *
     * @param limit stops comparing when the result would be higher than this
     */
    double difference(Pixels other, int left, int top, double limit) {
        long sum = 0;
        long max = (long) (limit * 4 * pixels.length);
        for (int i = 0; i < pixels.length && sum <= max; i++) {
            int a = pixels[i];
            int b = other.get(left + i % width, top + i / width);
            if (a >>> 24 != 0 || b >>> 24 != 0) {
                for (int shift = 0; shift < 32; shift += 8) {
                    sum += Math.abs((a >>> shift & 255) - (b >>> shift & 255));
                }
            }
        }
        return sum / 4.0 / pixels.length;
    }
}
