package org.geysermc.integratedpack;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

public class BedrockResourcesWrapper {
    private static final String BEDROCK_RESOURCES_URL = "https://raw.githubusercontent.com/Mojang/bedrock-samples/refs/tags/v" + Constants.BEDROCK_TARGET_VERSION + "/resource_pack/%s";

    public static String getResourceAsString(String path) {
        return WebUtils.getAsString(BEDROCK_RESOURCES_URL.formatted(path));
    }

    /**
     * @return null if there is no such file
     */
    public static byte[] getResourceIfExists(String path) throws IOException {
        try (InputStream stream = getResource(path)) {
            return stream.readAllBytes();
        } catch (RuntimeException e) {
            if (e.getCause() instanceof FileNotFoundException) {
                return null;
            }
            throw e;
        }
    }

    public static InputStream getResource(String path) {
        return WebUtils.request(BEDROCK_RESOURCES_URL.formatted(path));
    }
}
