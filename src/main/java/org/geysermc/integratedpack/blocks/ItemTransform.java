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
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Arrays;
import java.util.List;

/**
 * How Java places an item in one display context, in the units of a Bedrock animation.
 */
public record ItemTransform(List<Double> position, List<Double> rotation, List<Double> scale) {
    /**
     * In the order of Java's ids.
     */
    public static final List<String> CONTEXTS = List.of("none", "thirdperson_lefthand", "thirdperson_righthand",
        "firstperson_lefthand", "firstperson_righthand", "head", "gui", "ground", "fixed", "on_shelf");

    /**
     * @return one for each context
     */
    public static List<ItemTransform> of(String item) {
        return CONTEXTS.stream().map(context -> of(model(BlockStates.itemModel(item, context)), context)).toList();
    }

    /**
     * The model of an item without changed components, null if it has none.
     */
    private static String model(JsonObject json) {
        return switch (json.get("type").getAsString()) {
            case "minecraft:model" -> json.get("model").getAsString();
            case "minecraft:special" -> json.get("base").getAsString();
            case "minecraft:composite" -> model(json.getAsJsonArray("models").get(0).getAsJsonObject());
            case "minecraft:condition" -> model(json.getAsJsonObject("on_false"));
            case "minecraft:select" -> model(json.getAsJsonObject("fallback"));
            case "minecraft:range_dispatch" -> model(json.has("fallback") ? json.getAsJsonObject("fallback")
                : json.getAsJsonArray("entries").get(0).getAsJsonObject().getAsJsonObject("model"));
            default -> null;
        };
    }

    private static ItemTransform of(String model, String context) {
        JsonObject transform = new JsonObject();
        for (JsonObject file : BlockStates.modelFiles(model)) {
            JsonObject display = file.has("display") ? file.getAsJsonObject("display") : new JsonObject();
            // Java mirrors the right hand if a model only has that one
            String name = display.has(context) ? context : context.replace("left", "right");
            if (display.has(name)) {
                transform = display.getAsJsonObject(name);
                break;
            }
        }
        double[] position = numbers(transform, "translation", 0);
        double[] rotation = numbers(transform, "rotation", 0);
        double[] scale = numbers(transform, "scale", 1);

        // Bedrock's x axis goes the other way, and Java mirrors what it holds in the left hand
        int mirrored = context.endsWith("lefthand") ? 1 : -1;
        double x = Math.toRadians(-rotation[0]);
        double y = Math.toRadians(mirrored * rotation[1]);
        double z = Math.toRadians(-mirrored * rotation[2]);
        // Java turns around z first and x last, Bedrock the other way around
        return new ItemTransform(rounded(mirrored * position[0], position[1], position[2]), rounded(
            Math.toDegrees(Math.atan2(Math.cos(x) * Math.sin(y) * Math.sin(z) + Math.sin(x) * Math.cos(z), Math.cos(x) * Math.cos(y))),
            Math.toDegrees(Math.asin(Math.cos(x) * Math.sin(y) * Math.cos(z) - Math.sin(x) * Math.sin(z))),
            Math.toDegrees(Math.atan2(Math.sin(x) * Math.sin(y) * Math.cos(z) + Math.cos(x) * Math.sin(z), Math.cos(y) * Math.cos(z)))
        ), rounded(scale));
    }

    private static double[] numbers(JsonObject transform, String name, double fallback) {
        JsonArray array = transform.getAsJsonArray(name);
        return array == null ? new double[] {fallback, fallback, fallback} : array.asList().stream().mapToDouble(JsonElement::getAsDouble).toArray();
    }

    private static List<Double> rounded(double... values) {
        return Arrays.stream(values).mapToObj(value -> Math.round(value * 10000) / 10000.0).toList();
    }
}
