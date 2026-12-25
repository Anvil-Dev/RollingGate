package dev.anvilcraft.rg.api.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import dev.anvilcraft.rg.RollingGate;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * JSON-persisted client configuration store for complex client data such as
 * shapes, favorites, item lists, schematics metadata, and presets under
 * {@code config/rolling_gate/<modid>/<name>.json}.
 */
public final class RGClientProfileStore {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type STRING_LIST_TYPE = new TypeToken<List<String>>() {}.getType();

    private RGClientProfileStore() {
    }

    /**
     * Returns the base RollingGate client config directory ({@code config/rolling_gate}).
     */
    public static @NotNull Path getRootDir() {
        return FMLPaths.CONFIGDIR.get().resolve(RollingGate.MODID);
    }

    /**
     * Returns the config directory for a specific mod ({@code config/rolling_gate/<modId>}).
     */
    public static @NotNull Path getModDir(@NotNull String modId) {
        return getRootDir().resolve(modId);
    }

    /**
     * Resolves a JSON file path under {@code config/rolling_gate/<modId>/<name>.json}.
     */
    public static @NotNull Path resolveFile(@NotNull String modId, @NotNull String name) {
        String fileName = name.endsWith(".json") ? name : name + ".json";
        return getModDir(modId).resolve(fileName);
    }

    /**
     * Loads a typed object from {@code config/rolling_gate/<modId>/<name>.json}, returning
     * {@code defaultSupplier.get()} if the file does not exist or fails to parse.
     */
    public static <T> T load(@NotNull String modId, @NotNull String name, @NotNull Class<T> type, @NotNull Supplier<T> defaultSupplier) {
        return load(modId, name, (Type) type, defaultSupplier);
    }

    /**
     * Loads a generic typed object from {@code config/rolling_gate/<modId>/<name>.json}.
     */
    public static <T> T load(@NotNull String modId, @NotNull String name, @NotNull Type type, @NotNull Supplier<T> defaultSupplier) {
        Path path = resolveFile(modId, name);
        if (!Files.exists(path)) {
            return defaultSupplier.get();
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            T result = GSON.fromJson(reader, type);
            return result != null ? result : defaultSupplier.get();
        } catch (Exception e) {
            RollingGate.LOGGER.warn("Failed to load RollingGate client profile {}: {}", path, e.getMessage());
            return defaultSupplier.get();
        }
    }

    /**
     * Saves an object as pretty-printed JSON to {@code config/rolling_gate/<modId>/<name>.json}.
     */
    public static void save(@NotNull String modId, @NotNull String name, @Nullable Object data) {
        Path path = resolveFile(modId, name);
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                GSON.toJson(data, writer);
            }
        } catch (IOException e) {
            RollingGate.LOGGER.error("Failed to save RollingGate client profile {}", path, e);
        }
    }

    /**
     * Loads a {@link JsonObject} from {@code config/rolling_gate/<modId>/<name>.json},
     * returning an empty {@link JsonObject} if absent or invalid.
     */
    public static @NotNull JsonObject loadJson(@NotNull String modId, @NotNull String name) {
        Path path = resolveFile(modId, name);
        if (!Files.exists(path)) {
            return new JsonObject();
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            JsonElement element = JsonParser.parseReader(reader);
            if (element != null && element.isJsonObject()) {
                return element.getAsJsonObject();
            }
        } catch (Exception e) {
            RollingGate.LOGGER.warn("Failed to parse JSON profile {}: {}", path, e.getMessage());
        }
        return new JsonObject();
    }

    /**
     * Saves a {@link JsonElement} to {@code config/rolling_gate/<modId>/<name>.json}.
     */
    public static void saveJson(@NotNull String modId, @NotNull String name, @NotNull JsonElement element) {
        save(modId, name, element);
    }

    /**
     * Loads a mutable list of strings from {@code config/rolling_gate/<modId>/<name>.json}.
     */
    public static @NotNull List<String> loadStringList(@NotNull String modId, @NotNull String name, @NotNull List<String> defaults) {
        List<String> loaded = load(modId, name, STRING_LIST_TYPE, () -> new ArrayList<>(defaults));
        return new ArrayList<>(loaded);
    }

    /**
     * Saves a list of strings to {@code config/rolling_gate/<modId>/<name>.json}.
     */
    public static void saveStringList(@NotNull String modId, @NotNull String name, @NotNull List<String> values) {
        save(modId, name, values);
    }
}
