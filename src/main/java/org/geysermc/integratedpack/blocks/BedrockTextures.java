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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.geysermc.integratedpack.BedrockResourcesWrapper;
import org.geysermc.integratedpack.Constants;
import org.geysermc.integratedpack.IntegratedPack;
import org.geysermc.integratedpack.JavaResources;
import org.geysermc.integratedpack.WebUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds Java's block textures in the files that Bedrock has anyway, so that the pack doesn't have to contain them.
 * <p>
 * Most files only have another name. Where Bedrock arranges a picture differently, like on beds and signs, this looks for the
 * same pixels.
 */
public class BedrockTextures {
    /**
     * Pictures that differ by less than this, from 0 to 255, count as the same.
     */
    private static final double SAME = 4;
    /**
     * The same if Bedrock's picture has to be turned first. Its redstone lines also have other shades.
     */
    private static final double SAME_TURNED = 12;
    /**
     * Bedrock drew these differently, so only parts that are really the same can be somewhere else.
     */
    private static final Set<String> OTHER_STYLE = Set.of("block/bamboo_large_leaves", "block/bamboo_small_leaves", "block/bubble_coral_block",
        "block/cocoa_stage2", "block/frogspawn", "block/kelp", "block/kelp_plant", "block/redstone_dust_dot", "block/redstone_torch",
        "block/respawn_anchor_top", "block/scaffolding_side", "block/soul_fire_1", "block/water_still",
        "entity/chest/copper_weathered_left", "entity/player/wide/steve");

    /**
     * @param frame the first frame
     * @param frameTime how many ticks it shows a frame, 0 if it isn't animated
     * @param files the Bedrock files that can contain it
     */
    public record JavaTexture(Pixels frame, boolean isVisible, boolean isTransparent, int frameTime, List<File> files) {
        /**
         * Whether Bedrock doesn't have it.
         */
        public boolean isMissing() {
            return isVisible && files.isEmpty();
        }
    }

    /**
     * The part of a Bedrock texture that shows the same as a part of a Java texture.
     *
     * @param uv the left, top, right and bottom end of the part in pixels
     * @param rotation how far it's turned clockwise
     */
    public record Part(File file, float[] uv, int rotation) {
        public boolean isOpaque() {
            int left = (int) Math.floor(Math.min(uv[0], uv[2]));
            int top = (int) Math.floor(Math.min(uv[1], uv[3]));
            int right = (int) Math.ceil(Math.max(uv[0], uv[2]));
            int bottom = (int) Math.ceil(Math.max(uv[1], uv[3]));
            return file.frame.cut(left, top, right - left, bottom - top).isOpaque();
        }
    }

    /**
     * @param height the height of all frames together
     * @param frame the first frame
     */
    public record File(String path, int height, Pixels frame) {
        public int width() {
            return frame.width();
        }

        public int frames() {
            return height / frame.height();
        }
    }

    private final Map<String, JavaTexture> javaTextures = new ConcurrentHashMap<>();
    private final Map<String, String> bedrockFiles = BedrockResourcesWrapper.listTextures(Constants.BEDROCK_TARGET_VERSION);
    private final Map<String, Optional<File>> files = new ConcurrentHashMap<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final Set<String> missing = ConcurrentHashMap.newKeySet();
    private final Set<String> usedNames = ConcurrentHashMap.newKeySet();
    /**
     * The Bedrock names of Java's textures, from GeyserMC's pack converter.
     */
    private final JsonObject names;
    /**
     * Those that aren't in there. An empty list means that displays have to hold the block or item.
     */
    private final JsonObject moreNames;

    public BedrockTextures() throws IOException {
        names = JsonParser.parseString(WebUtils.getAsString(Constants.TEXTURE_NAMES_URL)).getAsJsonObject();
        try (var stream = BedrockTextures.class.getResourceAsStream("/block_textures.json")) {
            moreNames = JsonParser.parseString(new String(stream.readAllBytes())).getAsJsonObject();
        }
    }

    /**
     * The files that can contain a Java texture.
     */
    private List<File> files(String texture) {
        for (Map.Entry<String, JsonElement> entry : moreNames.entrySet()) {
            if (texture.matches(entry.getKey())) {
                usedNames.add(entry.getKey());
                List<JsonElement> paths = entry.getValue().getAsJsonArray().asList();
                List<File> files = paths.stream().flatMap(path -> file(texture.replaceFirst(entry.getKey(), path.getAsString())).stream()).toList();
                if (files.size() < paths.size()) {
                    missing.add(texture);
                }
                return files;
            }
        }
        String kind = texture.startsWith("item/") ? "item" : "block";
        String name = texture.substring(texture.indexOf('/') + 1);
        JsonElement renamed = names.getAsJsonObject(kind).get(name);
        if (renamed != null && renamed.isJsonArray()) {
            renamed = renamed.getAsJsonArray().get(0);
        }
        List<File> files = file("textures/" + kind + "s/" + (renamed == null ? name : renamed.getAsString()))
            .or(() -> file("textures/" + kind + "s/" + name)).stream().toList();
        if (files.isEmpty()) {
            missing.add(texture);
        }
        return files;
    }

    /**
     * Fails the build if block_textures.json has to change. Only the end of the conversion knows all of it.
     */
    public void check() {
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Bedrock doesn't have " + new TreeSet<>(missing) + ". Add their paths to block_textures.json, or [] if displays have to hold the block or item");
        }
        Set<String> unused = new TreeSet<>(moreNames.keySet());
        unused.removeAll(usedNames);
        if (!unused.isEmpty()) {
            throw new IllegalStateException("No texture uses these lines of block_textures.json: " + unused);
        }
    }

    private Optional<File> file(String path) {
        return files.computeIfAbsent(path, key -> {
            try {
                String file = bedrockFiles.get(path);
                return file == null ? Optional.empty() : Optional.of(read(path, BedrockResourcesWrapper.getCachedResource(file), file.endsWith(".tga")));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    private static File read(String path, byte[] content, boolean isTga) throws IOException {
        BufferedImage image = isTga ? readTga(content) : ImageIO.read(new ByteArrayInputStream(content));
        boolean animated = path.startsWith("textures/blocks/") && image.getHeight() % image.getWidth() == 0;
        return new File(path, image.getHeight(), Pixels.of(image, animated ? image.getWidth() : image.getHeight()));
    }

    /**
     * Java can't read these. Bedrock's have 32 bits per pixel, and some are run-length encoded.
     */
    private static BufferedImage readTga(byte[] content) {
        ByteBuffer file = ByteBuffer.wrap(content).order(ByteOrder.LITTLE_ENDIAN);
        boolean encoded = content[2] == 10;
        boolean fromTop = (content[17] & 32) != 0;
        int width = file.getShort(12);
        int height = file.getShort(14);
        if (!encoded && content[2] != 2 || content[16] != 32) {
            throw new IllegalArgumentException("Can't read this kind of TGA file");
        }
        file.position(18 + content[0]);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < width * height; ) {
            // How many pixels follow, plus 128 if they all have the same color
            int header = encoded ? file.get() & 255 : 0;
            int color = file.getInt();
            for (int left = header % 128; left >= 0; left--, i++) {
                image.setRGB(i % width, fromTop ? i / width : height - 1 - i / width, color);
                if (header < 128 && left > 0) {
                    color = file.getInt();
                }
            }
        }
        return image;
    }

    public JavaTexture java(String texture) {
        return javaTextures.computeIfAbsent(texture, key -> {
            try {
                String path = "assets/minecraft/textures/" + texture + ".png";
                BufferedImage image = JavaResources.getAsImage(path);
                JsonObject animation = JavaResources.exists(path + ".mcmeta") ? JsonParser.parseString(JavaResources.getAsText(path + ".mcmeta")).getAsJsonObject().getAsJsonObject("animation") : null;
                int frameTime = animation == null ? 0 : animation.has("frametime") ? animation.get("frametime").getAsInt() : 1;
                Pixels frame = Pixels.of(image, animation == null ? image.getHeight() : Math.min(image.getWidth(), image.getHeight()));
                boolean visible = frame.isVisible();
                return new JavaTexture(frame, visible, frame.isTransparent(), frameTime, visible ? files(texture) : List.of());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /**
     * @return the Bedrock file that shows the same as the whole Java texture, null if there is none or if it has several frames
     */
    public File same(String texture) {
        Pixels java = java(texture).frame;
        for (File file : java(texture).files) {
            if (java.width() == file.width() && java.height() == file.frame.height() && java.difference(file.frame, 0, 0, SAME) < SAME) {
                return file.frames() == 1 ? file : null;
            }
            if (!OTHER_STYLE.contains(texture) && warned.add(texture)) {
                IntegratedPack.warn(file.path + " isn't the same as Java's " + texture + ", so displays hold the item");
            }
        }
        return null;
    }

    public Part find(Box.Picture picture) {
        List<File> files = java(picture.texture().name()).files;
        Pixels java = java(picture.texture().name()).frame;
        float left = picture.uv()[0] / 16 * java.width();
        float top = picture.uv()[1] / 16 * java.height();
        float right = picture.uv()[2] / 16 * java.width();
        float bottom = picture.uv()[3] / 16 * java.height();
        // Whole pixels
        int x = (int) Math.floor(Math.min(left, right));
        int y = (int) Math.floor(Math.min(top, bottom));
        int width = (int) Math.ceil(Math.max(left, right)) - x;
        int height = (int) Math.ceil(Math.max(top, bottom)) - y;
        Pixels part = java.cut(x, y, width, height);

        File first = files.getFirst();
        boolean sameSize = java.width() == first.width() && java.height() == first.frame.height();
        Part samePlace = new Part(first, new float[] {left, top, right, bottom}, picture.rotation());
        // The client ignores the alpha channel of snowy grass, it's 0 everywhere
        if (!first.frame.isVisible() || sameSize && part.difference(first.frame, x, y, SAME) < SAME) {
            return samePlace;
        }

        // Turns and mirrors the part until it is somewhere in the file
        Part best = null;
        boolean otherStyle = OTHER_STYLE.contains(picture.texture().name());
        double bestDifference = !sameSize ? 255 : otherStyle ? SAME : SAME_TURNED;
        for (int i = 0; i < 8; i++) {
            boolean mirrored = i >= 4;
            int turns = i % 4;
            Pixels turned = mirrored ? part.mirror() : part;
            for (int turn = 0; turn < turns; turn++) {
                turned = turned.turn();
            }
            for (File file : files) {
                for (int fileY = 0; fileY <= file.frame.height() - turned.height(); fileY++) {
                    for (int fileX = 0; fileX <= file.width() - turned.width(); fileX++) {
                        double difference = turned.difference(file.frame, fileX, fileY, bestDifference);
                        if (difference < bestDifference) {
                            bestDifference = difference;
                            // Turning it back makes another corner the first one
                            float[][] corners = {{left, top}, {right, top}, {right, bottom}, {left, bottom}};
                            float[] start = move(corners[(4 - turns) % 4], x, y, width, height, mirrored, turns);
                            float[] end = move(corners[(6 - turns) % 4], x, y, width, height, mirrored, turns);
                            best = new Part(file, new float[] {fileX + start[0], fileY + start[1], fileX + end[0], fileY + end[1]},
                                Math.floorMod(picture.rotation() - turns * 90, 360));
                        }
                    }
                }
            }
        }
        if (!otherStyle && bestDifference >= (sameSize ? SAME_TURNED : SAME) && warned.add(picture.texture().name())) {
            IntegratedPack.warn(first.path + " looks different from Java's " + picture.texture().name());
        }
        return best == null ? samePlace : best;
    }

    /**
     * Where a point of the Java texture is after mirroring and turning the part of it.
     */
    private static float[] move(float[] point, int left, int top, int width, int height, boolean mirrored, int turns) {
        float x = mirrored ? width - (point[0] - left) : point[0] - left;
        float y = point[1] - top;
        for (int turn = 0; turn < turns; turn++) {
            float oldX = x;
            x = (turn % 2 == 0 ? height : width) - y;
            y = oldX;
        }
        return new float[] {x, y};
    }
}
