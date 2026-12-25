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

/**
 * A side of a box in a Java model.
 */
public enum Face {
    DOWN(new int[][] {{0, 0, 1}, {1, 0, 1}, {1, 0, 0}, {0, 0, 0}}),
    UP(new int[][] {{0, 1, 0}, {1, 1, 0}, {1, 1, 1}, {0, 1, 1}}),
    NORTH(new int[][] {{1, 1, 0}, {0, 1, 0}, {0, 0, 0}, {1, 0, 0}}),
    SOUTH(new int[][] {{0, 1, 1}, {1, 1, 1}, {1, 0, 1}, {0, 0, 1}}),
    WEST(new int[][] {{0, 1, 0}, {0, 1, 1}, {0, 0, 1}, {0, 0, 0}}),
    EAST(new int[][] {{1, 1, 1}, {1, 1, 0}, {1, 0, 0}, {1, 0, 1}});

    /**
     * Where the corners of the texture go, clockwise from its top left: 0 is the lower and 1 the upper end of the box
     * on the x, y and z axis.
     */
    private final int[][] corners;

    Face(int[][] corners) {
        this.corners = corners;
    }

    float[] corner(int index, float[] from, float[] to) {
        float[] corner = new float[3];
        for (int axis = 0; axis < 3; axis++) {
            corner[axis] = corners[index][axis] == 0 ? from[axis] : to[axis];
        }
        return corner;
    }

    /**
     * The part of the texture that Java uses if the model doesn't say so: the one at the same place in the block.
     */
    float[] defaultUv(float[] from, float[] to) {
        float[] start = defaultUv(corner(0, from, to));
        float[] end = defaultUv(corner(2, from, to));
        return new float[] {start[0], start[1], end[0], end[1]};
    }

    private float[] defaultUv(float[] point) {
        float x = point[0], y = point[1], z = point[2];
        return switch (this) {
            case DOWN -> new float[] {x, 16 - z};
            case UP -> new float[] {x, z};
            case NORTH -> new float[] {16 - x, 16 - y};
            case SOUTH -> new float[] {x, 16 - y};
            case WEST -> new float[] {z, 16 - y};
            case EAST -> new float[] {16 - z, 16 - y};
        };
    }
}
