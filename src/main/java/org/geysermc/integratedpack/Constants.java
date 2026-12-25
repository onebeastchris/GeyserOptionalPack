package org.geysermc.integratedpack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

public class Constants {
    public static final String JAVA_TARGET_VERSION = "26.4-pre-3";
    public static final String BEDROCK_TARGET_VERSION = "1.26.70.26-preview";
    public static final String CB_DATA_COMMIT_HASH = "dd2130a5f71c598cd6ce59e15bf4af29fdfe5be0";
    public static final String TEXTURE_NAMES_URL = "https://raw.githubusercontent.com/GeyserMC/PackConverter/8aa1be6128a414fab7ac9348341f59a94cf34181/converter/src/main/resources/mappings/textures.json";

    public static final Gson GSON = new GsonBuilder()
        .setPrettyPrinting()
        .disableHtmlEscaping()
        .create();
}
