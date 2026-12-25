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

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Map;

/**
 * The colors that Java mixes into gray textures. It has these in its code and not in a file. A block display doesn't
 * have a biome, so the same colors apply everywhere.
 */
final class BlockTints {
    private static final int NONE = -1;
    private static final int GRASS = 0x7CBD6B;

    private BlockTints() {
    }

    static int of(String block, Map<String, String> properties, int index) {
        switch (block) {
            case "pink_petals", "wildflowers" -> {
                return index == 1 ? GRASS : NONE;
            }
            case "grass_block", "large_fern", "tall_grass", "fern", "short_grass", "potted_fern", "bush" -> {
                return index == 0 ? GRASS : NONE;
            }
        }
        if (index != 0) {
            return NONE;
        }
        return switch (block) {
            case "vine", "oak_leaves", "jungle_leaves", "acacia_leaves", "dark_oak_leaves", "mangrove_leaves" -> 0x48B518;
            case "spruce_leaves" -> 0x619961;
            case "birch_leaves" -> 0x80A755;
            case "bamboo" -> 0x67A124; // Not tinted in Java, but Bedrock's texture is brighter
            case "leaf_litter" -> 0x5C3C32;
            case "lily_pad" -> 0x71C35C;
            case "attached_melon_stem", "attached_pumpkin_stem" -> 0xE0C71C;
            case "melon_stem", "pumpkin_stem" -> {
                int age = Integer.parseInt(properties.get("age"));
                yield age * 32 << 16 | 255 - age * 8 << 8 | age * 4;
            }
            case "redstone_wire" -> {
                float power = Integer.parseInt(properties.get("power")) / 15f;
                yield part(power * 0.6f + (power > 0 ? 0.4f : 0.3f)) << 16 | part(power * power * 0.7f - 0.5f) << 8 | part(power * power * 0.6f - 0.7f);
            }
            case "white_wall_banner" -> 0xF9FFFE;
            case "orange_wall_banner" -> 0xF9801D;
            case "magenta_wall_banner" -> 0xC74EBD;
            case "light_blue_wall_banner" -> 0x3AB3DA;
            case "yellow_wall_banner" -> 0xFED83D;
            case "lime_wall_banner" -> 0x80C71F;
            case "pink_wall_banner" -> 0xF38BAA;
            case "gray_wall_banner" -> 0x474F52;
            case "light_gray_wall_banner" -> 0x9D9D97;
            case "cyan_wall_banner" -> 0x169C9C;
            case "purple_wall_banner" -> 0x8932B8;
            case "blue_wall_banner" -> 0x3C44AA;
            case "brown_wall_banner" -> 0x835432;
            case "green_wall_banner" -> 0x5E7C16;
            case "red_wall_banner" -> 0xB02E26;
            case "black_wall_banner" -> 0x1D1D21;
            case "bamboo_sapling", "cherry_leaves", "lava_cauldron", "pale_oak_leaves", "powder_snow_cauldron", "stonecutter", "sugar_cane", "water_cauldron" -> NONE;
            default -> throw new IllegalArgumentException("Look up the color of " + block + " in Java's BlockColors");
        };
    }

    /**
     * @param tints the colors in the item's file
     */
    static int of(JsonArray tints, int index) {
        if (tints == null || index >= tints.size()) {
            return NONE;
        }
        JsonObject tint = tints.get(index).getAsJsonObject();
        return tint.get("type").getAsString().equals("minecraft:grass") ? GRASS : tint.get("value").getAsInt() & 0xFFFFFF;
    }

    private static int part(float value) {
        return (int) (Math.clamp(value, 0, 1) * 255);
    }
}
