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

package org.geysermc.integratedpack.renderers;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSerializer;
import org.geysermc.integratedpack.BedrockResourcesWrapper;
import org.geysermc.integratedpack.Constants;
import org.geysermc.integratedpack.IntegratedPack;
import org.geysermc.integratedpack.JavaResources;
import org.geysermc.integratedpack.Resources;
import org.geysermc.integratedpack.blocks.BedrockTextures;
import org.geysermc.integratedpack.blocks.BlockStates;
import org.geysermc.integratedpack.blocks.Box;
import org.geysermc.integratedpack.blocks.Face;
import org.geysermc.integratedpack.blocks.ItemTransform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Converts Java's models for displays. Bedrock can only hold simple blocks in 3D, and never in the shape of their block
 * state, so this covers every block and block item. The textures are Bedrock's own files.
 * <p>
 * Bedrock draws a model with only one texture, so there is one model per texture, and a render controller for the first
 * texture of all block displays, one for the second and so on. Item displays have their own. A display has a property for
 * the models and one for the textures, so that blocks of the same shape share their models. The states of a block share them
 * too: Geyser sends which parts of the models a state has. It reads the values for a block state from display_models.json.
 */
public class DisplayModelRenderer implements Renderer {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private static final List<String> MATERIALS = List.of("default", "transparent", "tinted", "opaque");
    /**
     * Displays of these are empty on Java too.
     */
    private static final Set<String> INVISIBLE = Set.of("air", "barrier", "bubble_column", "cave_air", "lava", "light", "moving_piston", "structure_void",
        "void_air", "water");
    /**
     * Flat items that need a model, because the client holds panes in 3D, draws bows with its own model that always has the light of the
     * world, and moves amethyst buds. Weeping vines get another picture, and the eggs of horses their old one, which vanilla's
     * older entity files still name. How it holds icicles and maces isn't known.
     */
    private static final String HELD_DIFFERENTLY = "(.*_)?glass_pane|bow|(small|medium|large)_amethyst_bud|icicle|mace|weeping_vines|((skeleton_|zombie_)?horse|donkey|mule)_spawn_egg";
    /**
     * Flat items that need a model, because the client lights them up in a hand like their block, from reverse engineering. On Java,
     * they are as dark as the place they are in.
     */
    private static final String LIGHT_SOURCES = "(.*_)?(lantern|torch)|amethyst_cluster|brown_mushroom|firefly_bush|glow_lichen|ice_crystal|lava_bucket|sea_pickle";
    /**
     * The client works out the rules for all of these in every frame, even for a display whose model has no parts. More of them would
     * save few models.
     */
    private static final int MAX_PARTS = 8;

    /**
     * What a block state or item looks like.
     *
     * @param models one for each texture
     * @param x how far to turn the models, see {@link BlockStates.Part}
     * @param animation the ticks per frame, plus 1000 times the number of frames, plus 100000 times a bit for each texture that
     * moves, or 0
     */
    private record Look(List<JsonObject> models, List<String> textures, int x, float y, int tint, int animation) {
    }

    /**
     * @param models one for each texture, for several states
     * @param parts a bit for each part of the models that is only there in some states, set if this state has it
     */
    private record Shape(List<JsonObject> models, int parts) {
    }

    /**
     * What one of the two display entities can show, in the order of the numbers that Geyser sends. When a player joins, the client
     * makes a mesh of every model for every entity that lists it, so each entity only lists its own.
     */
    private record Lists(Map<List<JsonObject>, Shape> shapes, List<List<JsonObject>> models, List<List<String>> textures) {
    }

    private BedrockTextures textures;

    @Override
    public String getName() {
        return "Display Models";
    }

    @Override
    public void render() throws IOException {
        textures = new BedrockTextures();

        Map<String, Map<String, Look>> blocks = convert("assets/minecraft/blockstates/", block -> blockLooks(new BlockStates(block)));
        Set<String> invisible = blocks.keySet().stream().filter(block -> blocks.get(block).isEmpty()).collect(Collectors.toSet());
        if (!invisible.equals(INVISIBLE)) {
            throw new IllegalStateException("Expected only " + INVISIBLE + " to have no model, but it's " + invisible + ". Java may draw the others in code");
        }
        Map<String, Look> items = convert("assets/minecraft/items/", item -> {
            List<Box> boxes = BlockStates.itemBoxes(item);
            if (item.endsWith("_banner") || item.equals("decorated_pot")) {
                return null; // Only the client can draw patterns and sherds
            }
            boolean isStatue = item.endsWith("_golem_statue");
            if (isStatue) {
                // Java turns these upside down as an item, and their display transforms turn them back in most contexts
                boxes = new BlockStates(item).boxes(List.of(), Map.of("copper_golem_pose", "standing")).stream().map(box -> box.move(0, 8, 0)).toList();
            } else if (BlockStates.isItemDrawnInCode(item)) {
                // These look like the block in one of its states
                return Stream.of("", "facing=up", "facing=south", "facing=south,type=single", "rotation=8")
                    .map(blocks.getOrDefault(item, Map.of())::get).filter(Objects::nonNull).findFirst().orElse(null);
            }
            return isMissingTexture(boxes) ? null : look(boxes, 0, isStatue ? 180 : 0);
        });
        // With a model, an item gets the exact light of Java's brightness override. That costs nothing if a block has its picture, but
        // every other one takes up to 64 KB of graphics memory from the moment a player joins
        Map<String, Look> flatItems = convert("assets/minecraft/items/", item -> item.matches(HELD_DIFFERENTLY + "|" + LIGHT_SOURCES)
            || String.valueOf(BlockStates.flatTexture(item, "none")).startsWith("block/") ? flatLook(item, "none") : null);
        // Java shows tridents, spyglasses and spears as an icon, but only in some contexts
        for (String context : ItemTransform.CONTEXTS) {
            convert("assets/minecraft/items/", item -> Objects.equals(BlockStates.flatTexture(item, context), BlockStates.flatTexture(item, "none")) ? null : flatLook(item, context))
                .forEach((item, look) -> flatItems.put(item + "/" + ItemTransform.CONTEXTS.indexOf(context), look));
        }
        textures.check();
        Map<String, List<ItemTransform>> transforms = convert("assets/minecraft/items/", ItemTransform::of);
        Map<List<ItemTransform>, Integer> transformNumbers = number(transforms.values().stream(), 0);
        writeItemAnimation(transformNumbers.keySet());

        Lists blockLists = lists(blocks.values().stream().map(Map::values).toList());
        Lists itemLists = lists(Stream.concat(items.values().stream(), flatItems.values().stream()).map(List::of).toList());
        Map<JsonObject, Integer> geometries = number(Stream.of(blockLists, itemLists).flatMap(lists -> lists.models.stream()).flatMap(List::stream), 0);
        Map<String, Integer> paths = number(Stream.of(blockLists, itemLists).flatMap(lists -> lists.textures.stream()).flatMap(List::stream), 0);
        writeModels(geometries.keySet(), paths);
        JsonObject entity = read("entity/block_display.entity.json");
        writeEntities("block", entity.deepCopy(), blockLists, geometries, paths);
        writeEntities("item", entity, itemLists, geometries, paths);
        writeLooks(blocks, items, flatItems, blockLists, itemLists, transforms, transformNumbers);
        info("Converted " + blockLists.models.size() + " models for " + blocks.size() + " blocks and " + itemLists.models.size() + " for " + (items.size() + flatItems.size()) + " items with " + paths.size() + " textures");
    }

    /**
     * @param groups looks that can share their models
     */
    private static Lists lists(Collection<? extends Collection<Look>> groups) {
        Map<List<JsonObject>, Shape> shapes = new LinkedHashMap<>();
        groups.forEach(looks -> merge(looks, shapes));
        // The controller of the second texture only needs to know the models that have one, and so on
        List<List<JsonObject>> models = shapes.values().stream().map(Shape::models).distinct().sorted(Comparator.<List<JsonObject>>comparingInt(List::size)
            .thenComparing(list -> list.stream().map(DisplayModelRenderer::material).toList().toString())).toList();
        List<List<String>> textures = groups.stream().flatMap(Collection::stream).map(Look::textures).distinct().sorted(Comparator.comparing(List::size)).toList();
        return new Lists(shapes, models, textures);
    }

    /**
     * Converts several files at the same time, because this also downloads the textures.
     *
     * @return the results by name, in alphabetical order and without null
     */
    private static <T> Map<String, T> convert(String folder, Function<String, T> converter) {
        Map<String, T> converted = new ConcurrentSkipListMap<>();
        JavaResources.list(folder, ".json").parallelStream().forEach(name -> {
            T result = converter.apply(name);
            if (result != null) {
                converted.put(name, result);
            }
        });
        return converted;
    }

    /**
     * @return the looks by state, none if there is nothing to see. Null if the client has to hold the block, because it misses a texture
     */
    private Map<String, Look> blockLooks(BlockStates states) {
        Map<String, Look> looks = new LinkedHashMap<>();
        for (Map.Entry<Map<String, String>, List<BlockStates.Part>> state : states.states().entrySet()) {
            Map<String, String> properties = state.getKey();
            List<BlockStates.Part> parts = state.getValue();
            // Geyser turns a single model, so that all directions share it. It can't keep the textures from turning
            boolean isTurnedByGeyser = parts.size() == 1 && !parts.getFirst().lockUv();
            List<Box> boxes = states.boxes(isTurnedByGeyser ? List.of(parts.getFirst().unturned()) : parts, properties);
            if (isMissingTexture(boxes)) {
                return null;
            }
            Look look = isTurnedByGeyser ? look(boxes, parts.getFirst().x(), parts.getFirst().y()) : look(boxes, 0, 0);
            if (look != null) {
                looks.put(properties.entrySet().stream().map(Object::toString).collect(Collectors.joining(",")), look);
            }
        }
        return looks;
    }

    /**
     * For flat items that the client would hold differently.
     *
     * @return null if the client has to hold the item, because it isn't flat or Bedrock's picture differs
     */
    private Look flatLook(String item, String context) {
        String texture = BlockStates.flatTexture(item, context);
        BedrockTextures.File file = texture == null ? null : textures.same(texture);
        if (file == null) {
            return null;
        }
        if (file.width() == 16 && file.height() == 16 && !file.frame().isTransparent()) {
            JsonObject model = emptyModel(file, 0);
            model.add("cubes", flatBoxes(file));
            return new Look(List.of(model), List.of(file.path()), 0, 0, 0xFFFFFF, 0);
        }
        // The client makes this one from the texture, like for an item in a hand
        JsonObject model = emptyModel(file, textures.java(texture).isTransparent() ? 1 : 0);
        model.addProperty("flat_texture", file.path());
        // The client doesn't draw a display with a glint if its model has no cubes, an empty one is enough
        model.add("cubes", JsonParser.parseString("""
            [{"origin": [0, 0, 0], "size": [0, 0, 0], "uv": [0, 0]}]
            """));
        // The client lays the picture flat, this stands it up like Java. A "rotation" of the picture itself wouldn't turn its light
        return new Look(List.of(model), List.of(file.path()), 270, 180, 0xFFFFFF, 0);
    }

    /**
     * The shape of Java's flat items, for any picture: the front and back show all of it, and each column and row of pixels has a box
     * with only its two outer sides. The see-through pixels cut it out.
     */
    private static JsonArray flatBoxes(BedrockTextures.File file) {
        JsonArray boxes = new JsonArray();
        boxes.add(flatBox(file, 0, 0, 16, 16, Face.NORTH, new float[] {16, 0, 0, 16}, Face.SOUTH, new float[] {0, 0, 16, 16}));
        for (int i = 0; i < 16; i++) {
            // Only the middle of the pixels, the client could take the next one at their border
            float[] column = {i + 0.25F, 0, i + 0.75F, 16};
            float[] row = {0, i + 0.25F, 16, i + 0.75F};
            boxes.add(flatBox(file, i, 0, i + 1, 16, Face.WEST, column, Face.EAST, column));
            boxes.add(flatBox(file, 0, 15 - i, 16, 16 - i, Face.UP, row, Face.DOWN, row));
        }
        return boxes;
    }

    private static JsonObject flatBox(BedrockTextures.File file, int left, int bottom, int right, int top, Face first, float[] firstUv, Face second, float[] secondUv) {
        JsonObject faces = new JsonObject();
        faces.add(first.name().toLowerCase(), face(first, new BedrockTextures.Part(file, firstUv, 0)));
        faces.add(second.name().toLowerCase(), face(second, new BedrockTextures.Part(file, secondUv, 0)));
        return cube(new Box(new float[] {left, bottom, 7.5F}, new float[] {right, top, 8.5F}, new float[3], new float[3], Map.of()), faces);
    }

    private boolean isMissingTexture(List<Box> boxes) {
        return boxes.stream().flatMap(box -> box.faces().values().stream()).anyMatch(picture -> textures.java(picture.texture().name()).isMissing());
    }

    /**
     * @return null if there is nothing to see
     */
    private Look look(List<Box> boxes, int x, float y) {
        Map<String, JsonObject> models = new LinkedHashMap<>();
        Map<String, String> paths = new LinkedHashMap<>();
        Set<String> cutOut = new HashSet<>();
        int tint = 0xFFFFFF;
        Map<String, Integer> animations = new LinkedHashMap<>();
        for (Box box : boxes) {
            Map<String, JsonObject> faces = new LinkedHashMap<>();
            for (Map.Entry<Face, Box.Picture> face : box.faces().entrySet()) {
                BedrockTextures.JavaTexture java = textures.java(face.getValue().texture().name());
                if (!java.isVisible()) {
                    continue;
                }
                BedrockTextures.Part part = textures.find(face.getValue());
                int material = java.isTransparent() ? 1 : 0;
                if (face.getValue().texture().tint() != -1) {
                    tint = face.getValue().texture().tint();
                    material = 2;
                } else if (!part.file().frame().isVisible()) {
                    material = 3; // Bedrock ignores the alpha channel for snowy grass, others would hide it
                }
                String key = part.file().path() + material;
                paths.put(key, part.file().path());
                if (java.frameTime() >= 1000 || part.file().frames() >= 100) {
                    throw new IllegalStateException("geysermc:animation has no space for the frames of " + part.file().path());
                }
                if (java.frameTime() > 0) {
                    animations.put(key, part.file().frames() * 1000 + java.frameTime());
                }
                if (java.frameTime() > 0 || !part.isOpaque() || part.file().frame().isOpaque()) {
                    cutOut.add(key);
                }
                int finalMaterial = material;
                models.computeIfAbsent(key, k -> emptyModel(part.file(), finalMaterial));
                faces.computeIfAbsent(key, k -> new JsonObject()).add(face.getKey().name().toLowerCase(), face(face.getKey(), part));
            }
            faces.forEach((key, json) -> models.get(key).getAsJsonArray("cubes").add(cube(box, json)));
        }
        // From far away, the client mixes the pixels of a texture. See-through ones next to a picture, like on chests, would
        // cut holes into it, so models without any use the material that ignores them
        models.forEach((key, model) -> {
            if (material(model) == 0 && !cutOut.contains(key)) {
                model.addProperty("material", 3);
            }
        });
        // The outside of a honey block would hide the inside if it was drawn first. The order of the others doesn't
        // matter
        List<String> order = new ArrayList<>(models.keySet());
        order.sort(Comparator.comparingDouble(key -> material(models.get(key)) == 1 ? width(models.get(key)) : -material(models.get(key))));

        // shortcut: only the animation with the most frames plays, the glowing logs of campfires would need a second one
        int animation = animations.values().stream().max(Comparator.naturalOrder()).orElse(0);
        int bit = 100000;
        for (String key : order) {
            if (animations.containsKey(key) && animations.get(key) == animation % 100000) {
                animation += bit;
            }
            bit *= 2;
        }
        if (animation > 10_000_000) {
            throw new IllegalStateException("Too many textures, geysermc:animation can't be higher than 10000000");
        }

        // So that the same boxes in another order are the same model
        models.values().forEach(model -> model.getAsJsonArray("cubes").asList().sort(Comparator.comparing(JsonElement::toString)));
        return models.isEmpty() ? null : new Look(order.stream().map(models::get).toList(), order.stream().map(paths::get).toList(), x, y, tint, animation);
    }

    /**
     * Puts states with the same materials into the same models. Boxes that always appear together are one part. If a block has too
     * many parts, the rest of its states get other models.
     */
    private static void merge(Collection<Look> looks, Map<List<JsonObject>, Shape> shapes) {
        Map<List<JsonObject>, List<List<JsonObject>>> statesByMaterials = looks.stream().map(Look::models).distinct()
            .filter(models -> !shapes.containsKey(models))
            .collect(Collectors.groupingBy(models -> models.stream().map(DisplayModelRenderer::withoutBoxes).toList(), LinkedHashMap::new, Collectors.toList()));
        statesByMaterials.forEach((empty, states) -> {
            int first = 0;
            for (int end = 1; end <= states.size(); end++) {
                if (end == states.size() || parts(states.subList(first, end + 1)).size() > MAX_PARTS) {
                    mergeStates(empty, states.subList(first, end), shapes);
                    first = end;
                }
            }
        });
    }

    /**
     * @param empty the models of the states without their boxes
     */
    private static void mergeStates(List<JsonObject> empty, List<List<JsonObject>> states, Map<List<JsonObject>, Shape> shapes) {
        Map<BitSet, Integer> parts = parts(states);
        List<JsonObject> merged = new ArrayList<>();
        for (int i = 0; i < empty.size(); i++) {
            Map<JsonElement, BitSet> boxes = boxes(states, i);
            JsonObject bones = new JsonObject();
            bones.add("", new JsonArray());
            if (boxes.values().stream().anyMatch(parts::containsKey)) {
                // Also those that stay empty: models with the same bones share a skeleton, and every display updates all skeletons in every frame
                IntStream.range(0, MAX_PARTS).forEach(part -> bones.add("_" + part, new JsonArray()));
            }
            boxes.forEach((box, users) -> bones.getAsJsonArray(parts.containsKey(users) ? "_" + parts.get(users) : "").add(box));
            JsonObject model = empty.get(i).deepCopy();
            model.add("bones", bones);
            merged.add(model);
        }
        for (int state = 0; state < states.size(); state++) {
            int shown = 0;
            for (Map.Entry<BitSet, Integer> part : parts.entrySet()) {
                if (part.getKey().get(state)) {
                    shown |= 1 << part.getValue();
                }
            }
            shapes.put(states.get(state), new Shape(merged, shown));
        }
    }

    /**
     * @return the numbers of the parts that not all states have. The key is which of the states have it
     */
    private static Map<BitSet, Integer> parts(List<List<JsonObject>> states) {
        Map<BitSet, Integer> parts = new LinkedHashMap<>();
        for (int texture = 0; texture < states.getFirst().size(); texture++) {
            for (BitSet users : boxes(states, texture).values()) {
                if (users.cardinality() < states.size()) {
                    parts.putIfAbsent(users, parts.size());
                }
            }
        }
        return parts;
    }

    /**
     * @return the boxes with that texture, and which of the states have them
     */
    private static Map<JsonElement, BitSet> boxes(List<List<JsonObject>> states, int texture) {
        Map<JsonElement, BitSet> boxes = new LinkedHashMap<>();
        for (int i = 0; i < states.size(); i++) {
            for (JsonElement box : states.get(i).get(texture).getAsJsonArray("cubes")) {
                boxes.computeIfAbsent(box, key -> new BitSet()).set(i);
            }
        }
        return boxes;
    }

    private static JsonObject withoutBoxes(JsonObject model) {
        JsonObject empty = model.deepCopy();
        empty.remove("cubes");
        return empty;
    }

    private static JsonObject emptyModel(BedrockTextures.File file, int material) {
        JsonObject model = new JsonObject();
        model.addProperty("material", material);
        model.addProperty("texture_width", file.width());
        model.addProperty("texture_height", file.height());
        model.add("cubes", new JsonArray());
        return model;
    }

    /**
     * Bedrock's x axis goes the other way.
     */
    private static JsonObject cube(Box box, JsonObject faces) {
        float[] from = box.from();
        float[] to = box.to();
        JsonObject cube = new JsonObject();
        cube.add("origin", numbers(8 - to[0], from[1] - 8, from[2] - 8));
        cube.add("size", numbers(to[0] - from[0], to[1] - from[1], to[2] - from[2]));
        if (box.isTurned()) {
            cube.add("pivot", numbers(8 - box.origin()[0], box.origin()[1] - 8, box.origin()[2] - 8));
            cube.add("rotation", numbers(-box.rotation()[0], -box.rotation()[1], box.rotation()[2]));
        }
        cube.add("uv", faces);
        return cube;
    }

    /**
     * Bedrock turns the textures at the top and bottom by 180 degrees.
     */
    private static JsonObject face(Face face, BedrockTextures.Part part) {
        float left = part.uv()[0];
        float top = part.uv()[1];
        float right = part.uv()[2];
        float bottom = part.uv()[3];
        boolean flip = face == Face.UP || face == Face.DOWN;
        JsonObject json = new JsonObject();
        json.add("uv", flip ? numbers(right, bottom) : numbers(left, top));
        json.add("uv_size", flip ? numbers(left - right, top - bottom) : numbers(right - left, bottom - top));
        if (part.rotation() != 0) {
            json.addProperty("uv_rotation", part.rotation());
        }
        return json;
    }

    private static JsonArray numbers(float... values) {
        JsonArray array = new JsonArray();
        for (float value : values) {
            array.add(Math.round(value * 1000) / 1000.0);
        }
        return array;
    }

    private static void writeModels(Collection<JsonObject> models, Map<String, Integer> paths) throws IOException {
        JsonObject empty = read("models/entity/display.geo.json").getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        JsonArray geometries = new JsonArray();
        for (JsonObject model : models) {
            JsonObject geometry = empty.deepCopy();
            JsonObject description = geometry.getAsJsonObject("description");
            description.addProperty("identifier", "geometry.geysermc.display_" + geometries.size());
            description.add("texture_width", model.get("texture_width"));
            description.add("texture_height", model.get("texture_height"));
            // The last bone is for the item in the hand, which a display with a model doesn't have
            JsonArray bones = geometry.getAsJsonArray("bones");
            JsonObject hand = bones.remove(bones.size() - 1).getAsJsonObject();
            model.getAsJsonObject("bones").asMap().forEach((name, boxes) -> {
                JsonObject bone = hand.deepCopy();
                bone.addProperty("name", "part_" + MATERIALS.get(material(model)) + name);
                if (!boxes.getAsJsonArray().isEmpty()) {
                    bone.add("cubes", boxes);
                }
                if (model.has("flat_texture")) {
                    // The picture goes from 0 to 16 and is 1 thick, this puts it in the middle
                    bone.add("texture_meshes", JsonParser.parseString("""
                        [{"texture": "t%d", "local_pivot": [8, 0.5, 8], "use_pixel_depth": true}]
                        """.formatted(paths.get(model.get("flat_texture").getAsString()))));
                }
                bones.add(bone);
            });
            geometries.add(geometry);
        }
        JsonObject file = new JsonObject();
        file.addProperty("format_version", "1.21.0");
        file.add("minecraft:geometry", geometries);
        write("models/entity/display_models.geo.json", file);
    }

    /**
     * The controller of the second texture only draws the models that have one, and so on. They take the material from the name of
     * a model's bone, because the client copies the choice of a material for every bone of every geometry.
     *
     * @return the controllers with the conditions to use them
     */
    private static JsonArray writeRenderControllers(String entity, Lists lists, Map<JsonObject, Integer> geometries, Map<String, Integer> paths) throws IOException {
        List<List<JsonObject>> models = lists.models;
        List<List<String>> textures = lists.textures;
        JsonArray conditions = new JsonArray();
        JsonObject controllers = new JsonObject();
        JsonArray materials = new JsonArray();
        for (String material : MATERIALS) {
            materials.add(rule(material.equals("default") ? "*" : "part_" + material + "*", "q.is_enchanted ? Material.%s_glint : Material.%s".formatted(material, material)));
        }
        for (int i = 0; i < models.getLast().size(); i++) {
            int slot = i;
            List<List<JsonObject>> slotModels = models.stream().filter(list -> list.size() > slot).toList();
            List<List<String>> slotTextures = textures.stream().filter(list -> list.size() > slot).toList();
            int firstModel = models.size() - slotModels.size() + 1;
            // shortcut: animated textures stay on their first frame while the item has a glint, revisit if Bedrock can move both
            JsonObject controller = JsonParser.parseString("""
                {
                  "arrays": {"geometries": {}, "textures": {}},
                  "geometry": "Array.models[v.model - %d]",
                  "textures": ["Array.textures[v.textures - %d]", "Texture.glint"],
                  "color": {"r": "v.red", "g": "v.green", "b": "v.blue", "a": 1},
                  "uv_anim": {"offset": [0, "v.frame * math.mod(math.floor(v.animated / %d), 2)"], "scale": [1, 1]}
                }
                """.formatted(firstModel, textures.size() - slotTextures.size(), 1 << slot)).getAsJsonObject();
            controller.add("materials", materials);
            JsonArray visibility = partVisibility(slotModels.stream().map(list -> list.get(slot)).toList());
            if (!visibility.isEmpty()) {
                controller.add("part_visibility", visibility); // The client refuses the whole file if one of these is empty
            }
            JsonObject arrays = controller.getAsJsonObject("arrays");
            arrays.getAsJsonObject("geometries").add("Array.models", GSON.toJsonTree(slotModels.stream().map(list -> "Geometry.m" + geometries.get(list.get(slot))).toList()));
            arrays.getAsJsonObject("textures").add("Array.textures",
                GSON.toJsonTree(slotTextures.stream().map(list -> "Texture.t" + paths.get(list.get(slot))).toList()));

            String name = "controller.render.geysermc." + entity + "_" + slot;
            controllers.add(name, controller);
            // ignore_lighting can't be Molang, so a display with Java's brightness override gets its own controllers
            JsonObject lit = controller.deepCopy();
            lit.addProperty("ignore_lighting", true);
            lit.addProperty("light_color_multiplier", "v.brightness");
            controllers.add(name + "_lit", lit);
            conditions.add(rule(name, "!v.lit && v.model >= " + firstModel));
            conditions.add(rule(name + "_lit", "v.lit && v.model >= " + firstModel));
        }
        JsonObject file = new JsonObject();
        file.addProperty("format_version", "1.8.0");
        file.add("render_controllers", controllers);
        write("render_controllers/" + entity + ".render_controllers.json", file);
        return conditions;
    }

    /**
     * @return a rule for each part that one of the models has boxes for: it is shown if Geyser sets its bit
     */
    private static JsonArray partVisibility(List<JsonObject> models) {
        JsonArray visibility = new JsonArray();
        for (int part = 0; part < MAX_PARTS; part++) {
            String bone = "_" + part;
            if (models.stream().map(model -> model.getAsJsonObject("bones").getAsJsonArray(bone)).anyMatch(boxes -> boxes != null && !boxes.isEmpty())) {
                visibility.add(rule("*" + bone, "math.mod(math.floor(v.hand / %d), 2)".formatted(1 << part)));
            }
        }
        return visibility;
    }

    private static JsonObject rule(String name, String molang) {
        JsonObject rule = new JsonObject();
        rule.addProperty(name, molang);
        return rule;
    }

    private static double width(JsonObject model) {
        return model.getAsJsonArray("cubes").asList().stream()
            .mapToDouble(cube -> cube.getAsJsonObject().getAsJsonArray("size").get(0).getAsDouble()).max().orElse(0);
    }

    private static int material(JsonObject model) {
        return model.get("material").getAsInt();
    }

    /**
     * The entities of both displays only differ in how they place the model, and in the models they have.
     */
    private static void writeEntities(String kind, JsonObject entity, Lists lists, Map<JsonObject, Integer> geometries, Map<String, Integer> paths) throws IOException {
        String name = kind + "_display";
        JsonObject description = entity.getAsJsonObject("minecraft:client_entity").getAsJsonObject("description");
        description.getAsJsonObject("animations").addProperty("placement", "animation.geysermc.display." + kind);
        // Only for displays that hold an item, so this one needs none of the models
        description.addProperty("identifier", "geysermc:" + name + "_lit");
        description.addProperty("held_item_ignores_lighting", true);
        write("entity/" + name + "_lit.entity.json", entity);
        description.remove("held_item_ignores_lighting");

        description.addProperty("identifier", "geysermc:" + name);
        lists.models.stream().flatMap(List::stream).map(geometries::get)
            .forEach(number -> description.getAsJsonObject("geometry").addProperty("m" + number, "geometry.geysermc.display_" + number));
        lists.textures.stream().flatMap(List::stream).forEach(path -> description.getAsJsonObject("textures").addProperty("t" + paths.get(path), path));
        description.getAsJsonArray("render_controllers").addAll(writeRenderControllers(name, lists, geometries, paths));
        write("entity/" + name + ".entity.json", entity);
    }

    /**
     * The time of a keyframe is the number of the item's transforms times 10, plus the id of the display context.
     */
    private static void writeItemAnimation(Collection<List<ItemTransform>> transforms) throws IOException {
        JsonObject file = read("animations/display.animation.json");
        JsonObject animation = file.getAsJsonObject("animations").getAsJsonObject("animation.geysermc.display.item");
        JsonObject position = new JsonObject();
        JsonObject rotation = new JsonObject();
        JsonObject scale = new JsonObject();
        for (List<ItemTransform> contexts : transforms) {
            for (ItemTransform transform : contexts) {
                String time = position.size() + ".0";
                position.add(time, GSON.toJsonTree(transform.position()));
                rotation.add(time, GSON.toJsonTree(transform.rotation()));
                scale.add(time, GSON.toJsonTree(transform.scale()));
            }
        }
        animation.addProperty("animation_length", position.size());
        JsonObject bone = animation.getAsJsonObject("bones").getAsJsonObject("placement");
        bone.add("position", position);
        bone.add("rotation", rotation);
        bone.add("scale", scale);
        write("animations/display.animation.json", file);
    }

    /**
     * @param looks a map with looks in it
     * @return the same with the numbers of the models and textures in the lists
     */
    private static JsonElement numbered(Map<String, ?> looks, Lists lists) {
        Map<List<JsonObject>, Integer> models = number(lists.models.stream(), 1);
        Map<List<String>, Integer> textures = number(lists.textures.stream(), 0);
        return new GsonBuilder().registerTypeAdapter(Look.class, (JsonSerializer<Look>) (look, type, context) -> {
            Shape shape = lists.shapes.get(look.models);
            return GSON.toJsonTree(List.of(models.get(shape.models), textures.get(look.textures), look.x, look.y, look.tint, look.animation, shape.parts));
        }).create().toJsonTree(looks);
    }

    private static void writeLooks(Map<String, Map<String, Look>> blocks, Map<String, Look> items, Map<String, Look> flatItems, Lists blockLists, Lists itemLists,
                                   Map<String, List<ItemTransform>> transforms, Map<List<ItemTransform>, Integer> transformNumbers) throws IOException {
        JsonObject file = new JsonObject();
        file.addProperty("pack_version", read("manifest.json").getAsJsonObject("header").getAsJsonArray("version").asList().stream()
            .map(JsonElement::getAsString).collect(Collectors.joining(".")));
        file.add("blocks", numbered(blocks, blockLists));
        Map<String, Look> allItems = new TreeMap<>(items);
        allItems.putAll(flatItems);
        file.add("items", numbered(allItems, itemLists));
        JsonObject transformJson = new JsonObject();
        transforms.forEach((item, contexts) -> transformJson.addProperty(item, transformNumbers.get(contexts)));
        file.add("transforms", transformJson);
        file.add("hands", hands(items.keySet(), transforms.keySet()));
        file.add("min_protocol", minProtocols(blocks, allItems));
        // Not in the pack, only Geyser needs it. One entry per line, so that changes in the mappings are readable
        Files.writeString(Path.of("display_models.json"), GSON.toJson(file).replace(",\"", ",\n\""));
    }

    /**
     * @param withModel the items that have a model that isn't flat
     * @param items all items
     * @return the number of the keyframe in the hand animation for each item that the client doesn't hold flat
     */
    private static JsonObject hands(Collection<String> withModel, Collection<String> items) throws IOException {
        JsonObject hands = new JsonObject();
        withModel.forEach(item -> hands.addProperty(item, 2)); // Older clients miss some of the textures and hold these like a block
        int handCount = read("animations/display.animation.json").getAsJsonObject("animations").getAsJsonObject("animation.geysermc.display.hand").get("animation_length").getAsInt();
        JsonParser.parseString(Resources.getAsText("held_items.json")).getAsJsonObject().asMap().forEach((pattern, hand) -> {
            List<String> matching = items.stream().filter(item -> item.matches(pattern)).toList();
            if (matching.isEmpty() || hand.getAsInt() >= handCount) {
                throw new IllegalStateException("No item or no keyframe for " + pattern + " in held_items.json");
            }
            matching.forEach(item -> hands.add(item, hand));
        });
        List<String> unknown = items.stream().filter(item -> BlockStates.isItemDrawnInCode(item) && !hands.has(item)).toList();
        if (!unknown.isEmpty()) {
            throw new IllegalStateException("Java draws " + unknown + " in code. Add them to code_models.json or held_items.json");
        }
        return hands;
    }

    /**
     * The first protocol whose client has all textures of a block and its item. Leaves out those that work everywhere.
     */
    private static JsonObject minProtocols(Map<String, Map<String, Look>> blocks, Map<String, Look> items) {
        Map<String, Set<String>> needed = new TreeMap<>();
        blocks.forEach((block, looks) -> looks.values().forEach(look -> needed.computeIfAbsent(block, key -> new HashSet<>()).addAll(look.textures)));
        items.forEach((item, look) -> needed.computeIfAbsent(item.split("/")[0], key -> new HashSet<>()).addAll(look.textures));
        JsonObject protocols = new JsonObject();
        Constants.BEDROCK_RELEASES.forEach((protocol, version) -> {
            Set<String> textures = BedrockResourcesWrapper.listTextures(version).keySet();
            needed.entrySet().removeIf(entry -> {
                boolean hasAll = textures.containsAll(entry.getValue());
                if (hasAll && protocol > Constants.BEDROCK_RELEASES.firstKey()) {
                    protocols.addProperty(entry.getKey(), protocol);
                }
                return hasAll;
            });
        });
        return protocols;
    }

    private static <T> Map<T, Integer> number(Stream<T> values, int first) {
        Map<T, Integer> numbers = new LinkedHashMap<>();
        values.forEach(value -> numbers.putIfAbsent(value, first + numbers.size()));
        return numbers;
    }

    private static JsonObject read(String path) throws IOException {
        return JsonParser.parseString(Files.readString(IntegratedPack.WORKING_PATH.resolve(path))).getAsJsonObject();
    }

    private static void write(String path, JsonObject json) throws IOException {
        Path file = IntegratedPack.WORKING_PATH.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(json));
    }
}
