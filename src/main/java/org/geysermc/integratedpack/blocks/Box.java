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

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

/**
 * A box of a Java model, in pixels.
 *
 * @param rotation how far the box is turned around the x, y and z axis, in degrees
 * @param origin the point it is turned around
 */
public record Box(float[] from, float[] to, float[] rotation, float[] origin, Map<Face, Picture> faces) {
    private static final float[] CENTER = {8, 8, 8};
    private static final float[] ZERO = {0, 0, 0};

    /**
     * @param uv the left, top, right and bottom end of the used part, from 0 to 16
     * @param rotation how far the texture is turned clockwise
     */
    public record Picture(Texture texture, float[] uv, int rotation) {
    }

    /**
     * @param tint the color to multiply the texture with
     */
    public record Texture(String name, int tint) {
    }

    /**
     * Turns the box around the center of the block, like the x and y of a block state file do.
     *
     * @param lockUv whether the textures don't turn with it
     */
    Box turn(int x, int y, boolean lockUv) {
        if (x == 0 && y == 0) {
            return this;
        }
        float[] start = turn(from, CENTER, x, y);
        float[] end = turn(to, CENTER, x, y);
        float[] newFrom = new float[3];
        float[] newTo = new float[3];
        for (int axis = 0; axis < 3; axis++) {
            newFrom[axis] = Math.min(start[axis], end[axis]);
            newTo[axis] = Math.max(start[axis], end[axis]);
        }

        Map<Face, Picture> newFaces = new EnumMap<>(Face.class);
        faces.forEach((face, picture) -> {
            float[][] corners = new float[3][];
            for (int i = 0; i < 3; i++) {
                corners[i] = turn(face.corner(i, new float[] {-1, -1, -1}, new float[] {1, 1, 1}), ZERO, x, y);
            }
            for (Face newFace : Face.values()) {
                for (int i = 0; i < 4; i++) {
                    if (isCorner(newFace, i, corners[0]) && isCorner(newFace, (i + 1) % 4, corners[1]) && isCorner(newFace, (i + 2) % 4, corners[2])) {
                        newFaces.put(newFace, lockUv
                            ? new Picture(picture.texture, turnUv(picture.uv, i), picture.rotation)
                            : new Picture(picture.texture, picture.uv, (picture.rotation + i * 90) % 360));
                    }
                }
            }
        });
        return new Box(newFrom, newTo, turn(rotation, ZERO, x, y), turn(origin, CENTER, x, y), newFaces);
    }

    public Box move(float x, float y, float z) {
        return new Box(new float[] {from[0] + x, from[1] + y, from[2] + z}, new float[] {to[0] + x, to[1] + y, to[2] + z},
            rotation, new float[] {origin[0] + x, origin[1] + y, origin[2] + z}, faces);
    }

    boolean isSamePlace(Box other) {
        return Arrays.equals(from, other.from) && Arrays.equals(to, other.to) && Arrays.equals(rotation, other.rotation);
    }

    Box grow(float pixels) {
        return new Box(new float[] {from[0] - pixels, from[1] - pixels, from[2] - pixels}, new float[] {to[0] + pixels, to[1] + pixels, to[2] + pixels},
            rotation, origin, faces);
    }

    public boolean isTurned() {
        return rotation[0] != 0 || rotation[1] != 0 || rotation[2] != 0;
    }

    private static float[] turnUv(float[] uv, int quarters) {
        return quarters == 0 ? uv : turnUv(new float[] {16 - uv[3], uv[0], 16 - uv[1], uv[2]}, quarters - 1);
    }

    private static boolean isCorner(Face face, int index, float[] corner) {
        float[] other = face.corner(index, new float[] {-1, -1, -1}, new float[] {1, 1, 1});
        return other[0] == corner[0] && other[1] == corner[1] && other[2] == corner[2];
    }

    private static float[] turn(float[] point, float[] center, int xTurn, int yTurn) {
        float x = point[0] - center[0];
        float y = point[1] - center[1];
        float z = point[2] - center[2];
        for (int i = 0; i < xTurn; i += 90) {
            float oldY = y;
            y = z;
            z = -oldY;
        }
        for (int i = 0; i < yTurn; i += 90) {
            float oldX = x;
            x = -z;
            z = oldX;
        }
        return new float[] {x + center[0], y + center[1], z + center[2]};
    }
}
