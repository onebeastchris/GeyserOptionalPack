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
import org.geysermc.integratedpack.IntegratedPack;
import org.geysermc.integratedpack.JavaResources;
import org.geysermc.integratedpack.blocks.BedrockTextures;
import org.geysermc.integratedpack.blocks.BlockStates;
import org.geysermc.integratedpack.blocks.Box;
import org.geysermc.integratedpack.blocks.Face;
import org.geysermc.integratedpack.blocks.ItemTransform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Converts Java's models for displays. Bedrock can only hold simple blocks in 3D, and never in the shape of their block
 * state, so this covers every block and block item. The textures are Bedrock's own files.
 * <p>
 * Bedrock draws a model with only one texture, so there is one model per texture, and a render controller for each of
 * them. A display has a property for the models and one for the textures, so that blocks of the same shape share their
 * models. Geyser reads the values for a block state from display_models.json.
 */
public class DisplayModelRenderer implements Renderer {
    private static final Gson GSON = new Gson();

    private static final List<String> MATERIALS = List.of("default", "transparent", "tinted", "opaque");

    /**
     * How many maps item frames can show, the same as in Geyser's MapLoader.
     */
    private static final int MAPS = 1024;

    /**
     * How far Java turns a frame that faces down, up, north, south, west or east, around the x axis and then the y axis:
     * https://mcsrc.dev/2/26.3/net/minecraft/client/renderer/entity/ItemFrameRenderer#L55-66
     */
    private static final int[][] FRAME_TURNS = {{90, 180}, {-90, 180}, {0, 0}, {0, 180}, {0, 90}, {0, -90}};
    /**
     * The same as the rotation of a cube.
     */
    private static final int[][] FRAME_CUBE_TURNS = {{90, 0, 0}, {-90, 0, 0}, {0, 180, 0}, {0, 0, 0}, {0, 90, 0}, {0, -90, 0}};

    /**
     * What a block state or item looks like.
     *
     * @param models one for each texture
     * @param x how far to turn the models, see {@link BlockStates.Part}
     * @param animation the ticks per frame, plus 1000 times the number of frames, plus 100000 times a bit for each texture that
     * moves, or 0
     */
    private record Look(List<JsonObject> models, List<String> textures, int x, int y, int tint, int animation) {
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
        Map<String, Look> items = convert("assets/minecraft/items/", item -> {
            List<Box> boxes = BlockStates.itemBoxes(item);
            return isMissingTexture(boxes) ? null : look(boxes, 0, 0);
        });
        Map<String, Look> flatItems = convert("assets/minecraft/items/", item -> flatLook(item, "none"));
        // Java shows tridents, spyglasses and spears as an icon, but only in some contexts
        for (String context : ItemTransform.CONTEXTS) {
            convert("assets/minecraft/items/", item -> flatItems.containsKey(item) ? null : flatLook(item, context))
                .forEach((item, look) -> flatItems.put(item + "/" + ItemTransform.CONTEXTS.indexOf(context), look));
        }
        Map<String, List<ItemTransform>> transforms = convert("assets/minecraft/items/", ItemTransform::of);
        Map<List<ItemTransform>, Integer> transformNumbers = number(transforms.values().stream(), 0);
        writeItemAnimation(transformNumbers.keySet());

        // The controller of the second texture only needs to know the models that have one, and so on
        List<Look> looks = Stream.of(blocks.values().stream().flatMap(block -> block.values().stream()), items.values().stream(), flatItems.values().stream())
            .flatMap(Function.identity()).toList();
        List<List<JsonObject>> models = looks.stream().map(Look::models).distinct().sorted(Comparator.<List<JsonObject>>comparingInt(List::size)
            .thenComparing(list -> list.stream().map(DisplayModelRenderer::material).toList().toString())).toList();
        List<List<String>> textures = looks.stream().map(Look::textures).distinct().sorted(Comparator.comparing(List::size)).toList();

        Map<JsonObject, Integer> geometries = number(models.stream().flatMap(List::stream), 0);
        Map<String, Integer> paths = number(textures.stream().flatMap(List::stream), 0);
        writeModels(geometries.keySet(), paths);
        JsonArray controllers = writeRenderControllers(models, textures, geometries, paths);
        writeEntities(geometries.size(), paths.keySet(), controllers);
        writeItemFrame(blocks.get("item_frame"), blocks.get("glow_item_frame"));
        writeLooks(blocks, items, flatItems, number(models.stream(), 1), number(textures.stream(), 0), transforms, transformNumbers);
        info("Converted " + models.size() + " models with " + paths.size() + " textures for " + blocks.size() + " blocks, " + items.size()
            + " items and " + flatItems.size() + " flat items");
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
     * @return null if the client has to hold the block, because it doesn't have a model or misses a texture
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
        return looks.isEmpty() ? null : looks;
    }

    /**
     * The client can't change the light of an item that it holds, and turns some to the side. So flat items have a model too,
     * which the client makes from the texture, like for the item in a hand.
     *
     * @return null if the client has to hold the item, because it isn't flat or Bedrock's picture differs
     */
    private Look flatLook(String item, String context) {
        String texture = BlockStates.flatTexture(item, context);
        BedrockTextures.File file = texture == null ? null : textures.same(texture);
        if (file == null) {
            return null;
        }
        JsonObject model = emptyModel(file, textures.java(texture).isTransparent() ? 1 : 0);
        model.addProperty("flat_texture", file.path());
        // The client lays the picture flat, this stands it up like Java. A "rotation" of the picture itself wouldn't turn its light
        return new Look(List.of(model), List.of(file.path()), 270, 180, 0xFFFFFF, 0);
    }

    private boolean isMissingTexture(List<Box> boxes) {
        return boxes.stream().flatMap(box -> box.faces().values().stream()).anyMatch(picture -> textures.java(picture.texture().name()).isMissing());
    }

    /**
     * @return null if there is nothing to see
     */
    private Look look(List<Box> boxes, int x, int y) {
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
        // The outside of a honey block would hide the inside if it was drawn first. The order of the others only makes the
        // conditions of the render controllers shorter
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
            for (JsonElement bone : geometry.getAsJsonArray("bones")) {
                if (bone.getAsJsonObject().get("name").getAsString().equals("model")) {
                    if (model.has("flat_texture")) {
                        // The picture goes from 0 to 16 and is 1 thick, this puts it in the middle
                        bone.getAsJsonObject().add("texture_meshes", JsonParser.parseString("""
                            [{"texture": "t%d", "local_pivot": [8, 0.5, 8], "use_pixel_depth": true}]
                            """.formatted(paths.get(model.get("flat_texture").getAsString()))));
                    } else {
                        bone.getAsJsonObject().add("cubes", model.get("cubes"));
                    }
                }
            }
            geometries.add(geometry);
        }
        JsonObject file = new JsonObject();
        file.addProperty("format_version", "1.21.0");
        file.add("minecraft:geometry", geometries);
        write("models/entity/display_models.geo.json", file);
    }

    /**
     * There is one controller for each material, because the client copies the choice of a material for every bone of every
     * geometry.
     *
     * @return the controllers with the conditions to use them
     */
    private static JsonArray writeRenderControllers(List<List<JsonObject>> models, List<List<String>> textures, Map<JsonObject, Integer> geometries, Map<String, Integer> paths) throws IOException {
        JsonArray conditions = new JsonArray();
        JsonObject controllers = new JsonObject();
        for (int i = 0; i < models.getLast().size(); i++) {
            int slot = i;
            List<List<JsonObject>> slotModels = models.stream().filter(list -> list.size() > slot).toList();
            List<List<String>> slotTextures = textures.stream().filter(list -> list.size() > slot).toList();
            int firstModel = models.size() - slotModels.size() + 1;
            for (int j = 0; j < MATERIALS.size(); j++) {
                int material = j;
                List<Boolean> used = slotModels.stream().map(list -> material(list.get(slot)) == material).toList();
                if (!used.contains(true)) {
                    continue;
                }
                JsonObject controller = JsonParser.parseString("""
                    {
                      "arrays": {"geometries": {}, "textures": {}},
                      "geometry": "Array.models[v.model - %d]",
                      "materials": [{"*": "Material.%s"}],
                      "textures": ["Array.textures[v.textures - %d]"],
                      "color": {"r": "v.red", "g": "v.green", "b": "v.blue", "a": 1},
                      "uv_anim": {"offset": [0, "v.frame * math.mod(math.floor(v.animated / %d), 2)"], "scale": [1, 1]}
                    }
                    """.formatted(firstModel, MATERIALS.get(material), textures.size() - slotTextures.size(), 1 << slot)).getAsJsonObject();
                JsonObject arrays = controller.getAsJsonObject("arrays");
                arrays.getAsJsonObject("geometries").add("Array.models", GSON.toJsonTree(slotModels.stream().map(list -> list.get(slot))
                    .map(model -> material(model) == material ? "Geometry.m" + geometries.get(model) : "Geometry.default").toList()));
                arrays.getAsJsonObject("textures").add("Array.textures",
                    GSON.toJsonTree(slotTextures.stream().map(list -> "Texture.t" + paths.get(list.get(slot))).toList()));

                String name = "controller.render.geysermc.display_" + slot + "_" + MATERIALS.get(material);
                controllers.add(name, controller);
                // ignore_lighting can't be Molang, so a display with Java's brightness override gets its own controllers
                JsonObject lit = controller.deepCopy();
                lit.addProperty("ignore_lighting", true);
                lit.addProperty("light_color_multiplier", "v.brightness");
                controllers.add(name + "_lit", lit);
                String shown = " && (" + condition(used, firstModel) + ")";
                JsonObject condition = new JsonObject();
                condition.addProperty(name, "!v.lit" + shown);
                conditions.add(condition);
                JsonObject litCondition = new JsonObject();
                litCondition.addProperty(name + "_lit", "v.lit" + shown);
                conditions.add(litCondition);
            }
        }
        JsonObject file = new JsonObject();
        file.addProperty("format_version", "1.8.0");
        file.add("render_controllers", controllers);
        write("render_controllers/display.render_controllers.json", file);
        return conditions;
    }

    /**
     * There are only a few ranges, since the models are sorted by their materials.
     */
    private static String condition(List<Boolean> used, int firstModel) {
        List<String> ranges = new ArrayList<>();
        for (int start = used.indexOf(true), end; start < used.size(); start = end + 1) {
            for (end = start; end < used.size() && used.get(end); end++) {
            }
            if (end > start) {
                ranges.add("(v.model >= " + (firstModel + start) + " && v.model < " + (firstModel + end) + ")");
            }
        }
        return String.join(" || ", ranges);
    }

    private static double width(JsonObject model) {
        return model.getAsJsonArray("cubes").asList().stream()
            .mapToDouble(cube -> cube.getAsJsonObject().getAsJsonArray("size").get(0).getAsDouble()).max().orElse(0);
    }

    private static int material(JsonObject model) {
        return model.get("material").getAsInt();
    }

    /**
     * The entities of both displays only differ in how they place the model.
     */
    private static void writeEntities(int models, Collection<String> paths, JsonArray controllers) throws IOException {
        JsonObject entity = read("entity/block_display.entity.json");
        JsonObject description = entity.getAsJsonObject("minecraft:client_entity").getAsJsonObject("description");
        for (int i = 0; i < models; i++) {
            description.getAsJsonObject("geometry").addProperty("m" + i, "geometry.geysermc.display_" + i);
        }
        int texture = 0;
        for (String path : paths) {
            description.getAsJsonObject("textures").addProperty("t" + texture++, path);
        }
        description.getAsJsonArray("render_controllers").addAll(controllers);
        write("entity/block_display.entity.json", entity);

        description.addProperty("identifier", "geysermc:item_display");
        description.getAsJsonObject("animations").addProperty("placement", "animation.geysermc.display.item");
        write("entity/item_display.entity.json", entity);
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

    private static void writeLooks(Map<String, Map<String, Look>> blocks, Map<String, Look> items, Map<String, Look> flatItems, Map<List<JsonObject>, Integer> models, Map<List<String>, Integer> textures,
                                   Map<String, List<ItemTransform>> transforms, Map<List<ItemTransform>, Integer> transformNumbers) throws IOException {
        Gson gson = new GsonBuilder().registerTypeAdapter(Look.class, (JsonSerializer<Look>) (look, type, context) -> GSON.toJsonTree(
            new int[] {models.get(look.models), textures.get(look.textures), look.x, look.y, look.tint, look.animation})).create();
        JsonObject file = new JsonObject();
        file.add("blocks", gson.toJsonTree(blocks));
        file.add("items", gson.toJsonTree(items));
        file.add("flat_items", gson.toJsonTree(flatItems)); // Separate, because these have no glint
        JsonObject transformJson = new JsonObject();
        transforms.forEach((item, contexts) -> transformJson.addProperty(item, transformNumbers.get(contexts)));
        file.add("transforms", transformJson);
        write("display_models.json", file);
    }

    /**
     * Item frames have their own entity without any scripts or animations, because a wall of maps has hundreds of them.
     * geysermc:frame is 0 for no wood, or 1 plus the side, plus 6 for a glowing frame, plus 12 for the wood behind a map.
     * geysermc:map is 0 for no map, or 1 plus Bedrock's id of the map. geysermc:map_placement is the side, plus 6 for each
     * quarter turn, plus 24 for a map without wood, plus 48 for a glowing frame.
     */
    private static void writeItemFrame(Map<String, Look> frame, Map<String, Look> glowing) throws IOException {
        JsonObject entity = read("entity/item_frame.entity.json");
        JsonObject description = entity.getAsJsonObject("minecraft:client_entity").getAsJsonObject("description");
        JsonArray geometries = new JsonArray();
        JsonObject controllers = new JsonObject();

        for (int i = 0; i < 2; i++) { // The planks and the background
            List<String> looks = new ArrayList<>();
            List<String> textures = new ArrayList<>();
            for (String state : List.of("map=false", "map=true")) {
                JsonObject model = frame.get(state).models().get(i);
                for (int side = 0; side < 6; side++) {
                    JsonObject turned = model.deepCopy();
                    for (JsonElement cube : turned.getAsJsonArray("cubes")) {
                        cube.getAsJsonObject().add("pivot", numbers(0, 0, 0));
                        // The client would take the rotation of a bone from the first geometry that has a bone in its place
                        cube.getAsJsonObject().add("rotation", GSON.toJsonTree(FRAME_CUBE_TURNS[side]));
                    }
                    String name = "wood" + i + "_" + state.substring(4) + "_" + side;
                    looks.add("Geometry." + name);
                    addFrameGeometry(geometries, description, name, turned, "cubes", turned.get("cubes"));
                }
                looks.addAll(looks.subList(looks.size() - 6, looks.size())); // Glowing frames have the same shape
                textures.addAll(Collections.nCopies(6, "Texture.wood" + i));
                textures.addAll(Collections.nCopies(6, "Texture.glowing" + i));
            }
            description.getAsJsonObject("textures").addProperty("wood" + i, frame.get("map=false").textures().get(i));
            description.getAsJsonObject("textures").addProperty("glowing" + i, glowing.get("map=false").textures().get(i));
            boolean isBackground = !frame.get("map=false").textures().get(i).equals(glowing.get("map=false").textures().get(i));
            // The map covers the background
            addFrameController(controllers, description, "wood" + i, "wood", "q.property('geysermc:frame') - 1", looks, "q.property('geysermc:frame') - 1", textures,
                "q.property('geysermc:frame') > 0" + (isBackground ? " && q.property('geysermc:map') == 0" : ""));
        }

        JsonObject mapSize = new JsonObject();
        mapSize.addProperty("texture_width", 128);
        mapSize.addProperty("texture_height", 128);
        List<String> squares = new ArrayList<>();
        for (int placement = 0; placement < 48; placement++) {
            squares.add("Geometry.map" + placement);
            addFrameGeometry(geometries, description, "map" + placement, mapSize, "poly_mesh", mapSquare(placement % 6, placement / 6 % 4, placement >= 24));
        }
        List<String> maps = new ArrayList<>();
        for (int map = 0; map < MAPS; map++) {
            maps.add("Texture.map" + map);
            // The client itself makes these textures, and gives them this name
            description.getAsJsonObject("textures").addProperty("map" + map, "map/" + map + "_0");
        }
        addFrameController(controllers, description, "map", "map", "q.property('geysermc:map_placement')", squares, "q.property('geysermc:map') - 1", maps,
            "q.property('geysermc:map') > 0 && q.property('geysermc:map_placement') < 48");
        addFrameController(controllers, description, "glowing_map", "map", "q.property('geysermc:map_placement') - 48", squares, "q.property('geysermc:map') - 1", maps,
            "q.property('geysermc:map') > 0 && q.property('geysermc:map_placement') >= 48").addProperty("ignore_lighting", true);

        JsonObject geometryFile = new JsonObject();
        geometryFile.addProperty("format_version", "1.21.0");
        geometryFile.add("minecraft:geometry", geometries);
        write("models/entity/item_frame.geo.json", geometryFile);
        JsonObject controllerFile = new JsonObject();
        controllerFile.addProperty("format_version", "1.8.0");
        controllerFile.add("render_controllers", controllers);
        write("render_controllers/item_frame.render_controllers.json", controllerFile);
        write("entity/item_frame.entity.json", entity);
    }

    private static void addFrameGeometry(JsonArray geometries, JsonObject entity, String name, JsonObject textureSize, String type, JsonElement content) {
        JsonObject geometry = JsonParser.parseString("""
            {
              "description": {
                "identifier": "geometry.geysermc.item_frame_%s",
                "texture_width": %s,
                "texture_height": %s,
                "visible_bounds_width": 2,
                "visible_bounds_height": 2,
                "visible_bounds_offset": [0, 0, 0]
              },
              "bones": [{"name": "frame", "pivot": [0, 0, 0]}]
            }
            """.formatted(name, textureSize.get("texture_width"), textureSize.get("texture_height"))).getAsJsonObject();
        geometry.getAsJsonArray("bones").get(0).getAsJsonObject().add(type, content);
        geometries.add(geometry);
        entity.getAsJsonObject("geometry").addProperty(name, "geometry.geysermc.item_frame_" + name);
    }

    private static JsonObject addFrameController(JsonObject controllers, JsonObject entity, String name, String material, String geometry, List<String> geometries,
                                                 String texture, List<String> textures, String condition) {
        JsonObject controller = JsonParser.parseString("""
            {
              "arrays": {"geometries": {"Array.geometries": %s}, "textures": {"Array.textures": %s}},
              "geometry": "Array.geometries[%s]",
              "materials": [{"*": "Material.%s"}],
              "textures": ["Array.textures[%s]"]
            }
            """.formatted(GSON.toJson(geometries), GSON.toJson(textures), geometry, material, texture)).getAsJsonObject();
        controllers.add("controller.render.geysermc.item_frame_" + name, controller);
        entity.getAsJsonArray("render_controllers").add(GSON.toJsonTree(Map.of("controller.render.geysermc.item_frame_" + name, condition)));
        return controller;
    }

    /**
     * The picture of a map where Java draws it: https://mcsrc.dev/2/26.3/net/minecraft/client/renderer/entity/ItemFrameRenderer#L74-87
     * Java doesn't shade it by its side. Bedrock shades by the normal, so that points up on every side.
     */
    private static JsonObject mapSquare(int side, int quarterTurns, boolean invisible) {
        double depth = (invisible ? 0.5 : 0.4375) - 1 / 128.0;
        double turn = Math.toRadians(quarterTurns * 90 + 180);
        double aroundX = Math.toRadians(FRAME_TURNS[side][0]);
        double aroundY = Math.toRadians(FRAME_TURNS[side][1]);
        JsonArray positions = new JsonArray();
        for (int[] corner : new int[][] {{0, 0}, {1, 0}, {1, 1}, {0, 1}}) {
            double x = (corner[0] - 0.5) * Math.cos(turn) - (corner[1] - 0.5) * Math.sin(turn);
            double y = (corner[0] - 0.5) * Math.sin(turn) + (corner[1] - 0.5) * Math.cos(turn);
            double turnedX = x * Math.cos(aroundY) + depth * Math.sin(aroundY);
            double z = -x * Math.sin(aroundY) + depth * Math.cos(aroundY);
            double turnedY = y * Math.cos(aroundX) - z * Math.sin(aroundX);
            double turnedZ = y * Math.sin(aroundX) + z * Math.cos(aroundX);
            positions.add(numbers((float) (16 * turnedX), (float) (16 * turnedY), (float) (-16 * turnedZ)));
        }
        // Bedrock counts these from the bottom of the texture
        JsonObject mesh = JsonParser.parseString("""
            {
              "normalized_uvs": true,
              "normals": [[0, 1, 0]],
              "uvs": [[0, 1], [1, 1], [1, 0], [0, 0]],
              "polys": [[[0, 0, 0], [1, 0, 1], [2, 0, 2], [3, 0, 3]]]
            }
            """).getAsJsonObject();
        mesh.add("positions", positions);
        return mesh;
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
