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
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.geysermc.integratedpack.JavaResources;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

/**
 * Reads a block state file and the models it refers to.
 */
public class BlockStates {
    /**
     * What Java draws in code instead of taking it from a model. Bedrock can't show the stars of end portals on an entity, sculk
     * comes closest.
     */
    private static final JsonObject CODE_MODELS;

    static {
        try (var stream = BlockStates.class.getResourceAsStream("/code_models.json")) {
            CODE_MODELS = JsonParser.parseString(new String(stream.readAllBytes())).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Displays always use this one to choose between random models.
     */
    private static final long SEED = 42;
    private static final Map<String, JsonObject> FILES = new ConcurrentHashMap<>();

    /**
     * The directions that a model is turned to by 0, 90, 180 and 270 degrees.
     */
    private static final List<String> DIRECTIONS = List.of("south", "west", "north", "east");

    private final String block;
    private final JsonObject definition;
    private final String codeModel;

    /**
     * A model and how far to turn it.
     */
    public record Part(String model, int x, float y, boolean lockUv) {
        public Part unturned() {
            return new Part(model, 0, 0, lockUv);
        }
    }

    public BlockStates(String block) {
        this.block = block;
        this.definition = read("blockstates/" + block);
        // Ender chests are never double
        this.codeModel = block.endsWith("_wall_banner") ? "wall_banner" : block.endsWith("_banner") ? "banner" : block.endsWith("chest") && !block.equals("ender_chest") ? "chest"
            : block.endsWith("shulker_box") ? "shulker_box" : block.endsWith("copper_golem_statue") ? "copper_golem_statue" : block.replace("_wall_", "_");
    }

    /**
     * The parts for all property values that look different.
     */
    public Map<Map<String, String>, List<Part>> states() {
        Map<Map<String, String>, List<Part>> states = new LinkedHashMap<>();
        boolean isShulkerBox = codeModel.equals("shulker_box");
        boolean isBanner = codeModel.endsWith("banner");
        boolean isStatue = codeModel.equals("copper_golem_statue");
        if (isHead() || isShulkerBox || isBanner || isStatue || codeModel.endsWith("chest") || codeModel.equals("decorated_pot")) {
            // The files of these don't mention their states
            List<Map<String, String>> all = new ArrayList<>(List.of(Map.of()));
            if ((isHead() || isBanner) && !isOnWall()) {
                combine(all, "rotation", IntStream.range(0, 16).mapToObj(String::valueOf).toList());
            } else {
                combine(all, "facing", isShulkerBox ? List.of("south", "west", "north", "east", "up", "down") : DIRECTIONS);
            }
            if (codeModel.equals("chest")) {
                combine(all, "type", List.of("single", "left", "right"));
            }
            if (isStatue) {
                combine(all, "copper_golem_pose", List.of("standing", "sitting", "running", "star"));
            }
            String model = choose(definition.getAsJsonObject("variants").get(""), SEED).model;
            for (Map<String, String> properties : all) {
                String facing = properties.get("facing");
                // Java's code turns the models of entities upside down
                int x = isHead() || isBanner || isStatue || "up".equals(facing) ? 180 : isShulkerBox && !facing.equals("down") ? 90 : 0;
                float y = facing == null ? (Integer.parseInt(properties.get("rotation")) * 22.5f + (isHead() ? 180 : 0)) % 360 : Math.max(0, DIRECTIONS.indexOf(facing)) * 90;
                states.put(properties, List.of(new Part(model, x, y, false)));
            }
            return states;
        }
        if (definition.has("variants")) {
            definition.getAsJsonObject("variants").entrySet().forEach(variant -> {
                Map<String, String> properties = new TreeMap<>();
                for (String property : variant.getKey().isEmpty() ? new String[0] : variant.getKey().split(",")) {
                    String[] parts = property.split("=");
                    properties.put(parts[0], parts[1]);
                }
                states.put(properties, List.of(choose(variant.getValue(), SEED)));
            });
            return states;
        }

        Map<String, Set<String>> values = new TreeMap<>();
        for (JsonElement part : definition.getAsJsonArray("multipart")) {
            if (part.getAsJsonObject().has("when")) {
                collectValues(part.getAsJsonObject().getAsJsonObject("when"), values);
            }
        }
        List<Map<String, String>> all = new ArrayList<>(List.of(Map.of()));
        values.forEach((property, options) -> {
            if (!options.contains("none") && !options.equals(Set.of("true", "false"))) {
                options.add(null); // The file doesn't name the values that add nothing
            }
            combine(all, property, options);
        });
        if (block.equals("redstone_wire")) {
            // Only changes the color, so the file doesn't mention it
            combine(all, "power", IntStream.range(0, 16).mapToObj(String::valueOf).toList());
        }
        all.forEach(properties -> states.put(properties, parts(properties)));
        return states;
    }

    private boolean isHead() {
        return CODE_MODELS.has(codeModel) && (block.endsWith("_head") || block.endsWith("_skull")); // Not piston heads
    }

    private boolean isOnWall() {
        return block.contains("_wall_");
    }

    private static void combine(List<Map<String, String>> all, String property, Iterable<String> options) {
        List<Map<String, String>> combined = new ArrayList<>();
        for (Map<String, String> properties : all) {
            for (String option : options) {
                Map<String, String> copy = new TreeMap<>(properties);
                if (option != null) {
                    copy.put(property, option);
                }
                combined.add(copy);
            }
        }
        all.clear();
        all.addAll(combined);
    }

    private static void collectValues(JsonObject condition, Map<String, Set<String>> values) {
        condition.entrySet().forEach(entry -> {
            if (entry.getValue().isJsonArray()) { // OR and AND
                entry.getValue().getAsJsonArray().forEach(other -> collectValues(other.getAsJsonObject(), values));
            } else {
                values.computeIfAbsent(entry.getKey(), key -> new LinkedHashSet<>())
                    .addAll(Arrays.asList(entry.getValue().getAsString().split("\\|")));
            }
        });
    }

    private List<Part> parts(Map<String, String> properties) {
        long seed = new Random(SEED).nextLong();
        List<Part> parts = new ArrayList<>();
        for (JsonElement part : definition.getAsJsonArray("multipart")) {
            JsonObject object = part.getAsJsonObject();
            if (!object.has("when") || matches(object.getAsJsonObject("when"), properties)) {
                parts.add(choose(object.get("apply"), seed));
            }
        }
        return parts;
    }

    private static boolean matches(JsonObject condition, Map<String, String> properties) {
        if (condition.has("OR")) {
            return condition.getAsJsonArray("OR").asList().stream().anyMatch(other -> matches(other.getAsJsonObject(), properties));
        }
        if (condition.has("AND")) {
            return condition.getAsJsonArray("AND").asList().stream().allMatch(other -> matches(other.getAsJsonObject(), properties));
        }
        return condition.entrySet().stream().allMatch(entry ->
            Arrays.asList(entry.getValue().getAsString().split("\\|")).contains(properties.get(entry.getKey())));
    }

    private static Part choose(JsonElement element, long seed) {
        JsonObject chosen = null;
        if (element.isJsonArray()) {
            JsonArray options = element.getAsJsonArray();
            int left = new Random(seed).nextInt(options.asList().stream().mapToInt(BlockStates::weight).sum());
            for (int i = 0; left >= 0; i++) {
                chosen = options.get(i).getAsJsonObject();
                left -= weight(chosen);
            }
        } else {
            chosen = element.getAsJsonObject();
        }
        int x = angle(chosen, "x");
        int y = angle(chosen, "y");
        int z = angle(chosen, "z");
        if (z != 0) {
            if (x != 0 || y != 0 || z != 180) {
                throw new IllegalArgumentException("Can't turn a model like " + chosen);
            }
            x = y = 180; // Together the same as turning it around z
        }
        return new Part(chosen.get("model").getAsString(), x, y, chosen.has("uvlock") && chosen.get("uvlock").getAsBoolean());
    }

    private static int angle(JsonObject variant, String axis) {
        return variant.has(axis) ? variant.get(axis).getAsInt() : 0;
    }

    private static int weight(JsonElement option) {
        return option.getAsJsonObject().has("weight") ? option.getAsJsonObject().get("weight").getAsInt() : 1;
    }

    /**
     * The boxes of an item's model, none if it isn't made of boxes.
     */
    public static List<Box> itemBoxes(String item) {
        return itemBoxes(read("items/" + item).getAsJsonObject("model"));
    }

    private static List<Box> itemBoxes(JsonObject json) {
        switch (json.get("type").getAsString()) {
            case "minecraft:model" -> {
                return boxes(new Part(json.get("model").getAsString(), 0, 0, false), index -> BlockTints.of(json.getAsJsonArray("tints"), index));
            }
            case "minecraft:composite" -> {
                List<Box> boxes = new ArrayList<>();
                for (JsonElement part : json.getAsJsonArray("models")) {
                    float[] offset = {0, 0, 0};
                    int y = 0;
                    if (part.getAsJsonObject().has("transformation")) {
                        JsonObject transformation = part.getAsJsonObject().getAsJsonObject("transformation");
                        offset = floats(transformation.getAsJsonArray("translation"));
                        float[] rotation = floats(transformation.getAsJsonArray("left_rotation"));
                        if (rotation[1] == 1) {
                            y = 180;
                            offset[0]--; // Java turns it around the corner of the block, not the center
                            offset[2]--;
                        } else if (rotation[3] != 1) {
                            throw new IllegalArgumentException("Can't turn a model like " + transformation);
                        }
                    }
                    for (Box box : itemBoxes(part.getAsJsonObject())) {
                        boxes.add(box.turn(0, y, false).move(offset[0] * 16, offset[1] * 16, offset[2] * 16));
                    }
                }
                return boxes;
            }
            default -> {
                return json.has("fallback") ? itemBoxes(json.getAsJsonObject("fallback")) : List.of();
            }
        }
    }

    public static boolean isItemDrawnInCode(String item) {
        return read("items/" + item).toString().contains("minecraft:special");
    }

    /**
     * The model of an item, which can depend on the display context.
     */
    static JsonObject itemModel(String item, String context) {
        JsonObject json = read("items/" + item).getAsJsonObject("model");
        if (!json.has("property") || !json.get("property").getAsString().equals("minecraft:display_context")) {
            return json;
        }
        return json.getAsJsonArray("cases").asList().stream().map(JsonElement::getAsJsonObject)
            .filter(option -> option.get("when").toString().contains('"' + context + '"')) // A string or a list of them
            .map(option -> option.getAsJsonObject("model")).findFirst().orElse(json.getAsJsonObject("fallback"));
    }

    /**
     * @return the texture of an item that Java always draws as the same flat picture in a display context, null for all others
     */
    public static String flatTexture(String item, String context) {
        JsonObject json = itemModel(item, context);
        if (json.has("on_false") && json.get("property").getAsString().matches("minecraft:(using_item|fishing_rod/cast)")) {
            json = json.getAsJsonObject("on_false"); // Nobody uses the item of a display
        }
        if (!json.get("type").getAsString().equals("minecraft:model") || json.has("tints")) {
            return null;
        }
        JsonObject textures = modelFiles(json.get("model").getAsString()).getFirst().getAsJsonObject("textures");
        // Only flat pictures have layers
        return textures != null && textures.keySet().equals(Set.of("layer0")) ? texture("layer0", textures.asMap()) : null;
    }

    public List<Box> boxes(List<Part> parts, Map<String, String> properties) {
        IntUnaryOperator tints = index -> BlockTints.of(block, properties, index);
        List<Box> boxes = new ArrayList<>();
        for (Part part : parts) {
            boxes.addAll(boxes(part, tints));
        }
        if (CODE_MODELS.has(codeModel)) {
            Map<String, JsonElement> textures = Set.of("chest", "ender_chest", "shulker_box", "copper_golem_statue").contains(codeModel) ? itemTextures() : Map.of();
            for (JsonElement element : CODE_MODELS.getAsJsonArray(codeModel)) {
                JsonObject box = element.getAsJsonObject();
                if (!box.has("when") || matches(box.getAsJsonObject("when"), properties)) {
                    boxes.add(isHead() && isOnWall() ? box(box, textures, tints).move(0, -4, 4) : box(box, textures, tints));
                }
            }
        }
        return boxes;
    }

    /**
     * Only the file of the item has the name.
     */
    private Map<String, JsonElement> itemTextures() {
        JsonObject item = read("items/" + block).getAsJsonObject("model");
        if (item.has("fallback")) { // The others are for Christmas
            item = item.getAsJsonObject("fallback");
        }
        String texture = item.getAsJsonObject("model").get("texture").getAsString().replace("minecraft:", "");
        if (codeModel.equals("copper_golem_statue")) {
            texture = texture.replace("textures/", "").replace(".png", "");
        } else {
            texture = (codeModel.equals("shulker_box") ? "entity/shulker/" : "entity/chest/") + texture;
        }
        return Map.of("single", new JsonPrimitive(texture), "left", new JsonPrimitive(texture + "_left"), "right", new JsonPrimitive(texture + "_right"));
    }

    private static List<Box> boxes(Part part, IntUnaryOperator tints) {
        Map<String, JsonElement> textures = new LinkedHashMap<>();
        JsonArray elements = null;
        for (JsonObject model : modelFiles(part.model)) {
            if (model.has("textures")) {
                model.getAsJsonObject("textures").entrySet().forEach(texture -> textures.putIfAbsent(texture.getKey(), texture.getValue()));
            }
            if (elements == null && model.has("elements")) {
                elements = model.getAsJsonArray("elements");
            }
        }

        List<Box> boxes = new ArrayList<>();
        for (JsonElement element : elements == null ? new JsonArray() : elements) {
            Box box = box(element.getAsJsonObject(), textures, tints);
            // Java draws an overlay over the same box, like on grass blocks
            boxes.add(boxes.stream().anyMatch(box::isSamePlace) ? box.grow(0.01f) : box);
        }
        return boxes.stream().map(box -> box.turn(part.x, (int) part.y, part.lockUv)).toList();
    }

    /**
     * @param tints the color for each tint index, -1 for none
     */
    private static Box box(JsonObject element, Map<String, JsonElement> textures, IntUnaryOperator tints) {
        float[] from = floats(element.getAsJsonArray("from"));
        float[] to = floats(element.getAsJsonArray("to"));

        Map<Face, Box.Picture> faces = new EnumMap<>(Face.class);
        for (Map.Entry<String, JsonElement> entry : (element.has("box_uv") ? unfold(element, from, to) : element.getAsJsonObject("faces")).entrySet()) {
            Face face = Face.valueOf(entry.getKey().toUpperCase());
            float[] topLeft = face.corner(0, from, to);
            if (Arrays.equals(topLeft, face.corner(1, from, to)) || Arrays.equals(topLeft, face.corner(3, from, to))) {
                continue; // The edge of a flat box
            }
            JsonObject json = entry.getValue().getAsJsonObject();
            String texture = texture(json.get("texture").getAsString(), textures);
            float[] uv = json.has("uv") ? floats(json.getAsJsonArray("uv")) : face.defaultUv(from, to);
            if (texture.equals("block/redstone_dust_dot")) {
                // Bedrock only has this as the middle of a cross
                from[0] = from[2] = 5;
                to[0] = to[2] = 12;
                for (int i = 0; i < uv.length; i++) {
                    uv[i] = Math.clamp(uv[i], 5, 12);
                }
            }
            int tint = json.has("tintindex") ? tints.applyAsInt(json.get("tintindex").getAsInt()) : -1;
            faces.put(face, new Box.Picture(new Box.Texture(texture, tint), uv,
                json.has("rotation") ? json.get("rotation").getAsInt() : 0));
        }

        float[] angles = new float[3];
        float[] origin = {8, 8, 8};
        if (element.has("rotation")) {
            JsonObject rotation = element.getAsJsonObject("rotation");
            origin = floats(rotation.getAsJsonArray("origin"));
            for (int axis = 0; axis < 3; axis++) {
                String name = "xyz".substring(axis, axis + 1);
                if (rotation.has(name)) {
                    angles[axis] = rotation.get(name).getAsFloat();
                } else if (rotation.has("axis") && rotation.get("axis").getAsString().equals(name)) {
                    angles[axis] = rotation.get("angle").getAsFloat();
                    if (rotation.has("rescale") && rotation.get("rescale").getAsBoolean()) {
                        // Stretches the box so that it still fills the block
                        float scale = (float) (1 / Math.cos(Math.toRadians(angles[axis])));
                        for (int other = 0; other < 3; other++) {
                            if (other != axis) {
                                from[other] = origin[other] + (from[other] - origin[other]) * scale;
                                to[other] = origin[other] + (to[other] - origin[other]) * scale;
                            }
                        }
                    }
                }
            }
        }
        return new Box(from, to, angles, origin, faces);
    }

    /**
     * The faces of a box as Java's code lays them out: the sides next to each other, below the bottom and top.
     */
    private static JsonObject unfold(JsonObject element, float[] from, float[] to) {
        float[] start = floats(element.getAsJsonArray("box_uv"));
        float scale = element.has("scale") ? element.get("scale").getAsFloat() : 1;
        // Java makes some boxes a bit larger or smaller, but not their textures
        int width = Math.round((to[0] - from[0]) / scale), height = Math.round((to[1] - from[1]) / scale), depth = Math.round((to[2] - from[2]) / scale);
        float north = start[0] + depth, east = north + width, south = east + depth;
        float top = start[1] + depth, bottom = top + height;
        Map<String, float[]> uvs = Map.of(
            "down", new float[] {north, start[1], east, top},
            "up", new float[] {east, top, east + width, start[1]},
            "west", new float[] {north, bottom, start[0], top},
            "north", new float[] {east, bottom, north, top},
            "east", new float[] {south, bottom, east, top},
            "south", new float[] {south + width, bottom, south, top});

        JsonObject faces = new JsonObject();
        uvs.forEach((name, pixels) -> {
            JsonArray uv = new JsonArray();
            for (int i = 0; i < 4; i++) {
                uv.add(pixels[i] * 16 / element.get(i % 2 == 1 && element.has("texture_height") ? "texture_height" : "texture_size").getAsInt());
            }
            JsonObject face = new JsonObject();
            face.add("uv", uv);
            face.add("texture", element.get("texture"));
            if (element.has("tintindex")) {
                face.add("tintindex", element.get("tintindex"));
            }
            faces.add(name, face);
        });
        if (element.has("without")) {
            faces.remove(element.get("without").getAsString());
        }
        return faces;
    }

    private static String texture(String name, Map<String, JsonElement> textures) {
        String variable = name.replace("#", "");
        while (textures.containsKey(variable)) {
            JsonElement value = textures.get(variable);
            variable = (value.isJsonObject() ? value.getAsJsonObject().get("sprite") : value).getAsString().replace("#", "");
        }
        return variable.replace("minecraft:", "");
    }

    private static float[] floats(JsonArray array) {
        float[] floats = new float[array.size()];
        for (int i = 0; i < floats.length; i++) {
            floats[i] = array.get(i).getAsFloat();
        }
        return floats;
    }

    /**
     * A model, its parent and so on.
     */
    static List<JsonObject> modelFiles(String name) {
        List<JsonObject> files = new ArrayList<>();
        while (name != null && !name.contains("builtin/")) { // Those are flat items and what Java draws in code
            JsonObject model = read("models/" + name.replace("minecraft:", ""));
            files.add(model);
            name = model.has("parent") ? model.get("parent").getAsString() : null;
        }
        return files;
    }

    static JsonObject read(String path) {
        return FILES.computeIfAbsent(path, key -> {
            try {
                return JsonParser.parseString(JavaResources.getAsText("assets/minecraft/" + path + ".json")).getAsJsonObject();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }
}
