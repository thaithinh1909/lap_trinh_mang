package com.hybridp2p.common.util;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Helper to load and save UTF-8 .properties files for client, admin, and server configuration.
 */
public final class ConfigUtil {

    private ConfigUtil() {
    }

    public static Properties load(String fileName) {
        Properties props = new Properties();
        File file = new File(fileName);
        if (file.exists() && file.isFile()) {
            try (InputStreamReader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
                props.load(reader);
            } catch (IOException ignored) {
            }
        }
        return props;
    }

    public static void save(String fileName, Properties props, String comments) {
        File file = new File(fileName);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            props.store(writer, comments);
        } catch (IOException ignored) {
        }
    }
}
