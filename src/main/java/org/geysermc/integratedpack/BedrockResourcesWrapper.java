package org.geysermc.integratedpack;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;

public class BedrockResourcesWrapper {
    private static final String BEDROCK_RESOURCES_URL = "https://raw.githubusercontent.com/Mojang/bedrock-samples/refs/tags/v" + Constants.BEDROCK_TARGET_VERSION + "/resource_pack/%s";
    private static final String BEDROCK_TEXTURES_URL = "https://api.github.com/repos/Mojang/bedrock-samples/git/trees/v%s:resource_pack/textures?recursive=1";

    public static String getResourceAsString(String path) {
        return WebUtils.getAsString(BEDROCK_RESOURCES_URL.formatted(path));
    }

    /**
     * @return the file of each texture that a release has, by the path without the extension
     */
    public static Map<String, String> listTextures(String version) {
        JsonObject list = JsonParser.parseString(new String(download(version + "/textures.json", BEDROCK_TEXTURES_URL.formatted(version)), StandardCharsets.UTF_8)).getAsJsonObject();
        if (list.get("truncated").getAsBoolean()) {
            throw new IllegalStateException("GitHub doesn't list all textures of " + version);
        }
        Map<String, String> textures = new HashMap<>();
        for (JsonElement file : list.getAsJsonArray("tree")) {
            String path = "textures/" + file.getAsJsonObject().get("path").getAsString();
            // The list is sorted, so a .tga replaces the .png. The client also prefers it
            if (path.endsWith(".png") || path.endsWith(".tga")) {
                textures.put(path.substring(0, path.length() - 4), path);
            }
        }
        return textures;
    }

    public static byte[] getCachedResource(String path) {
        return download(Constants.BEDROCK_TARGET_VERSION + "/" + path, BEDROCK_RESOURCES_URL.formatted(path));
    }

    /**
     * Keeps the file for the next build.
     */
    private static byte[] download(String name, String url) {
        try {
            Path file = IntegratedPack.TEMP_PATH.resolve(name);
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                // Not directly, so that an interrupted build doesn't leave half a file
                Path download = Path.of(file + ".download");
                try (InputStream stream = WebUtils.request(url)) {
                    Files.copy(stream, download, StandardCopyOption.REPLACE_EXISTING);
                }
                Files.move(download, file, StandardCopyOption.ATOMIC_MOVE);
            }
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static InputStream getResource(String path) {
        return WebUtils.request(BEDROCK_RESOURCES_URL.formatted(path));
    }
}
