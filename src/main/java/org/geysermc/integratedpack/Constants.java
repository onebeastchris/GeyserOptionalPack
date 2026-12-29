package org.geysermc.integratedpack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

public class Constants {
    public static final String JAVA_TARGET_VERSION = "26.4-pre-3";
    public static final String BEDROCK_TARGET_VERSION = "1.26.70.26-preview";
    /**
     * The releases that Geyser supports, by their protocol version. When the target moves on, its last release stays in here.
     */
    public static final SortedMap<Integer, String> BEDROCK_RELEASES = new TreeMap<>(Map.of(
        2168, "1.26.40.05",
        2193, "1.26.50.4",
        2225, "1.26.60.5",
        2259, BEDROCK_TARGET_VERSION));
    /**
     * Of the display_models.json that belongs to the version in manifest.json.
     */
    public static final String DISPLAY_MODELS_SHA256 = "eef6f5d62ce2ec99060980012012b5b789477ede092081ed20f15673ed550611";
    public static final String CB_DATA_COMMIT_HASH = "dd2130a5f71c598cd6ce59e15bf4af29fdfe5be0";
    public static final String TEXTURE_NAMES_URL = "https://raw.githubusercontent.com/GeyserMC/PackConverter/8aa1be6128a414fab7ac9348341f59a94cf34181/converter/src/main/resources/mappings/textures.json";

    public static final Gson GSON = new GsonBuilder()
        .setPrettyPrinting()
        .disableHtmlEscaping()
        .create();
}
