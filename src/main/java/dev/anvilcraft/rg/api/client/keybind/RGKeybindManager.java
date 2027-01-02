package dev.anvilcraft.rg.api.client.keybind;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.anvilcraft.rg.RollingGate;
import dev.anvilcraft.rg.api.RGRule;
import dev.anvilcraft.rg.api.client.RGClientProfileStore;
import dev.anvilcraft.rg.api.client.hud.RGClientNotifier;
import dev.anvilcraft.rg.client.RollingGateClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractCommandBlockEditScreen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Central registry and event dispatcher for multi-key {@link ChordKeybind}s.
 * Hooks into NeoForge input and screen events without requiring any Mixins,
 * and persists user bindings to {@code config/rolling_gate/keybinds.json}.
 */
public final class RGKeybindManager {
    private static final String KEYBINDS_FILE = "keybinds.json";
    private static final RGKeybindManager INSTANCE = new RGKeybindManager();

    private final Object registryLock = new Object();
    private final Map<String, ChordKeybind> keybinds = new LinkedHashMap<>();
    private final Map<String, SavedBinding> savedOverrides = new LinkedHashMap<>();
    private final LinkedHashSet<Integer> pressedKeys = new LinkedHashSet<>();
    private final Map<Integer, List<ChordKeybind>> deferredSinglePress = new HashMap<>();
    private @Nullable Screen lastScreen = null;
    private boolean initialized = false;
    private volatile boolean capturing = false;

    private RGKeybindManager() {
    }

    public static RGKeybindManager getInstance() {
        return INSTANCE;
    }

    /**
     * Registers NeoForge event listeners and loads persisted keybinds from disk.
     * Called automatically by {@link RollingGateClient}.
     */
    public void init() {
        boolean shouldRegisterListeners;
        synchronized (this.registryLock) {
            if (this.initialized) {
                return;
            }
            this.initialized = true;
            this.load();
            shouldRegisterListeners = true;
        }
        if (shouldRegisterListeners) {
            NeoForge.EVENT_BUS.addListener(this::onKeyInput);
            NeoForge.EVENT_BUS.addListener(this::onMouseInputPre);
            NeoForge.EVENT_BUS.addListener(this::onScreenKeyPressedPre);
            NeoForge.EVENT_BUS.addListener(this::onScreenKeyReleasedPre);
            NeoForge.EVENT_BUS.addListener(this::onScreenMousePressedPre);
            NeoForge.EVENT_BUS.addListener(this::onScreenMouseReleasedPre);
            NeoForge.EVENT_BUS.addListener(this::onClientTickPost);
            NeoForge.EVENT_BUS.addListener(this::onLoggingOut);
        }
    }

    /**
     * Registers a {@link ChordKeybind}. If a saved override exists on disk for its ID,
     * the saved binding is applied immediately.
     */
    public @NotNull ChordKeybind register(@NotNull ChordKeybind keybind) {
        synchronized (this.registryLock) {
            this.keybinds.put(keybind.getId(), keybind);
            SavedBinding saved = this.savedOverrides.get(keybind.getId());
            if (saved != null) {
                saved.applyTo(keybind);
            }
            return keybind;
        }
    }

    /**
     * Convenience helper that registers a chord hotkey toggling a boolean client {@link RGRule},
     * syncing it to config, and displaying an {@link RGClientNotifier} toast + action-bar message.
     */
    public @NotNull ChordKeybind registerRuleToggle(
        @NotNull String id,
        @NotNull RGRule<Boolean> rule,
        int... defaultKeys
    ) {
        Component name = Component.translatableWithFallback(rule.getNameTranslationKey(), rule.name());
        ChordKeybind keybind = ChordKeybind.builder(id)
            .namespace(rule.namespace())
            .category(rule.categories().length > 0 ? rule.categories()[0] : "hotkeys")
            .displayName(name)
            .defaultKeys(defaultKeys)
            .context(KeyContext.INGAME)
            .triggerMode(TriggerMode.PRESS)
            .onTrigger(() -> {
                boolean next = !Boolean.TRUE.equals(rule.getValue());
                RollingGateClient.CLIENT_RULE_MANAGER.setRuleValue(rule, next);
                RGClientNotifier.notifyRule(rule, next);
            })
            .build();
        return this.register(keybind);
    }

    /**
     * Unregisters a keybind by ID.
     */
    public void unregister(@NotNull String id) {
        synchronized (this.registryLock) {
            this.keybinds.remove(id);
        }
    }

    public @Nullable ChordKeybind getKeybind(@NotNull String id) {
        synchronized (this.registryLock) {
            return this.keybinds.get(id);
        }
    }

    public @NotNull Collection<ChordKeybind> getAllKeybinds() {
        synchronized (this.registryLock) {
            return List.copyOf(this.keybinds.values());
        }
    }

    public @NotNull List<ChordKeybind> getKeybindsByNamespace(@NotNull String namespace) {
        List<ChordKeybind> result = new ArrayList<>();
        synchronized (this.registryLock) {
            for (ChordKeybind kb : this.keybinds.values()) {
                if (kb.getNamespace().equals(namespace)) {
                    result.add(kb);
                }
            }
        }
        return result;
    }

    public @NotNull List<String> getNamespaces() {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        synchronized (this.registryLock) {
            for (ChordKeybind kb : this.keybinds.values()) {
                seen.add(kb.getNamespace());
            }
        }
        return new ArrayList<>(seen);
    }

    /**
     * Suspends hotkey dispatch while a GUI is capturing a new keybinding.
     */
    public void setCapturing(boolean capturing) {
        this.capturing = capturing;
        if (capturing) {
            this.clearPressedState();
        }
    }

    public boolean isCapturing() {
        return this.capturing;
    }

    public void clearPressedState() {
        this.pressedKeys.clear();
        this.deferredSinglePress.clear();
        for (ChordKeybind kb : this.snapshotKeybinds()) {
            kb.setActive(false);
        }
    }

    private List<ChordKeybind> snapshotKeybinds() {
        synchronized (this.registryLock) {
            return new ArrayList<>(this.keybinds.values());
        }
    }

    public @NotNull Path getKeybindsFile() {
        return RGClientProfileStore.getRootDir().resolve(KEYBINDS_FILE);
    }

    /**
     * Loads persisted keybind overrides from {@code config/rolling_gate/keybinds.json}.
     */
    public void load() {
        Path path = this.getKeybindsFile();
        if (!Files.exists(path)) {
            return;
        }
        try {
            String raw = Files.readString(path);
            JsonElement parsed = com.google.gson.JsonParser.parseString(raw);
            if (parsed == null || !parsed.isJsonObject()) {
                return;
            }
            JsonObject root = parsed.getAsJsonObject();
            synchronized (this.registryLock) {
                this.savedOverrides.clear();
                for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                    if (!entry.getValue().isJsonObject()) {
                        continue;
                    }
                    SavedBinding binding = SavedBinding.fromJson(entry.getValue().getAsJsonObject());
                    this.savedOverrides.put(entry.getKey(), binding);
                    ChordKeybind existing = this.keybinds.get(entry.getKey());
                    if (existing != null) {
                        binding.applyTo(existing);
                    }
                }
            }
        } catch (Exception e) {
            RollingGate.LOGGER.warn("Failed to load RollingGate keybinds from {}: {}", path, e.getMessage());
        }
    }

    /**
     * Saves all registered keybinds (plus any unloaded overrides) to {@code config/rolling_gate/keybinds.json}.
     */
    public void save() {
        JsonObject root = new JsonObject();
        synchronized (this.registryLock) {
            for (Map.Entry<String, SavedBinding> entry : this.savedOverrides.entrySet()) {
                if (!this.keybinds.containsKey(entry.getKey())) {
                    root.add(entry.getKey(), entry.getValue().toJson());
                }
            }
            for (ChordKeybind kb : this.keybinds.values()) {
                SavedBinding saved = SavedBinding.fromKeybind(kb);
                this.savedOverrides.put(kb.getId(), saved);
                root.add(kb.getId(), saved.toJson());
            }
        }
        Path path = this.getKeybindsFile();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, RGClientProfileStore.GSON.toJson(root));
        } catch (Exception e) {
            RollingGate.LOGGER.error("Failed to save RollingGate keybinds to {}", path, e);
        }
    }

    private void onKeyInput(@NotNull InputEvent.Key event) {
        if (this.capturing) return;
        Minecraft mc = Minecraft.getInstance();
        boolean inGui = mc.gui != null && mc.gui.screen() != null;
        if (inGui) {
            // GUI screens are handled via ScreenEvent.KeyPressed.Pre / KeyReleased.Pre
            if (event.getAction() == InputConstants.RELEASE) {
                this.handleKeyStateChange(event.getKey(), false, true);
            }
            return;
        }
        int action = event.getAction();
        if (action == InputConstants.PRESS) {
            this.handleKeyStateChange(event.getKey(), true, false);
        } else if (action == InputConstants.RELEASE) {
            this.handleKeyStateChange(event.getKey(), false, false);
        }
    }

    private void onMouseInputPre(@NotNull InputEvent.MouseButton.Pre event) {
        if (this.capturing) return;
        Minecraft mc = Minecraft.getInstance();
        boolean inGui = mc.gui != null && mc.gui.screen() != null;
        if (inGui) return;
        int encoded = ChordKeybind.mouseKey(event.getButton());
        int action = event.getAction();
        if (action == InputConstants.PRESS) {
            if (this.handleKeyStateChange(encoded, true, false)) {
                event.setCanceled(true);
            }
        } else if (action == InputConstants.RELEASE) {
            if (this.handleKeyStateChange(encoded, false, false)) {
                event.setCanceled(true);
            }
        }
    }

    private void onClientTickPost(@NotNull ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Screen current = mc.gui != null ? mc.gui.screen() : null;
        if (!mc.isWindowActive()) {
            if (!this.pressedKeys.isEmpty() || !this.deferredSinglePress.isEmpty()) {
                this.clearPressedState();
            }
            this.lastScreen = current;
            return;
        }
        if (current != this.lastScreen) {
            this.lastScreen = current;
            this.clearPressedState();
        }
    }

    private static boolean isTypingInTextInput(@Nullable Screen screen) {
        if (screen == null) return false;
        if (screen instanceof ChatScreen
            || screen instanceof AbstractSignEditScreen
            || screen instanceof AbstractCommandBlockEditScreen
            || screen instanceof BookEditScreen) {
            return true;
        }
        return screen.getFocused() instanceof EditBox editBox && editBox.canConsumeInput();
    }

    private void onScreenKeyPressedPre(@NotNull ScreenEvent.KeyPressed.Pre event) {
        if (this.capturing) return;
        if (isTypingInTextInput(event.getScreen())) {
            return;
        }
        if (this.handleKeyStateChange(event.getKey(), true, true)) {
            event.setCanceled(true);
        }
    }

    private void onScreenKeyReleasedPre(@NotNull ScreenEvent.KeyReleased.Pre event) {
        if (this.capturing) return;
        if (isTypingInTextInput(event.getScreen())) {
            int normalized = ChordKeybind.normalizeKeyCode(event.getKey());
            this.pressedKeys.remove(normalized);
            this.deferredSinglePress.remove(normalized);
            return;
        }
        if (this.handleKeyStateChange(event.getKey(), false, true)) {
            event.setCanceled(true);
        }
    }

    private void onScreenMousePressedPre(@NotNull ScreenEvent.MouseButtonPressed.Pre event) {
        if (this.capturing) return;
        int encoded = ChordKeybind.mouseKey(event.getButton());
        if (this.handleKeyStateChange(encoded, true, true)) {
            event.setCanceled(true);
        }
    }

    private void onScreenMouseReleasedPre(@NotNull ScreenEvent.MouseButtonReleased.Pre event) {
        if (this.capturing) return;
        int encoded = ChordKeybind.mouseKey(event.getButton());
        if (this.handleKeyStateChange(encoded, false, true)) {
            event.setCanceled(true);
        }
    }

    private void onLoggingOut(@NotNull ClientPlayerNetworkEvent.LoggingOut event) {
        this.clearPressedState();
    }

    /**
     * Returns whether {@code singleKey} is used as part of any multi-key chord in the current context.
     */
    private static boolean isPrefixOfAnyMultiKeyChord(List<ChordKeybind> snapshot, int singleKey, boolean inGui) {
        for (ChordKeybind other : snapshot) {
            if (other.isUnbound() || other.getKeys().size() <= 1) continue;
            if (!other.getContext().matches(inGui)) continue;
            if (other.isOrdered()) {
                if (other.getKeys().getFirst() == singleKey) {
                    return true;
                }
            } else if (other.getKeys().contains(singleKey)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Updates pressed-key state and dispatches matching keybinds.
     *
     * @return {@code true} if any triggered keybind requested {@link ChordKeybind#isCancelFurther()}.
     */
    private boolean handleKeyStateChange(int keyCode, boolean pressed, boolean inGui) {
        if (keyCode == InputConstants.UNKNOWN.getValue()) {
            return false;
        }
        int normalized = ChordKeybind.normalizeKeyCode(keyCode);
        if (pressed) {
            if (!this.pressedKeys.add(normalized)) {
                // Ignore key repeat
                return false;
            }
        } else {
            this.pressedKeys.remove(normalized);
        }

        List<Integer> held = new ArrayList<>(this.pressedKeys);
        boolean shouldCancel = false;
        boolean multiKeyTriggered = false;

        // Evaluate longer chords first so multi-key chords take priority over single-key bindings
        List<ChordKeybind> sorted = this.snapshotKeybinds();
        sorted.sort((a, b) -> Integer.compare(b.getKeys().size(), a.getKeys().size()));

        for (ChordKeybind kb : sorted) {
            if (kb.isUnbound()) continue;
            boolean contextMatches = kb.getContext().matches(inGui);
            boolean matchedNow = contextMatches && kb.matchesPressed(held);
            boolean wasActive = kb.isActive();

            if (matchedNow && !wasActive) {
                if (multiKeyTriggered && kb.getKeys().size() == 1) {
                    // A multi-key chord already consumed this press
                    continue;
                }
                kb.setActive(true);
                if (kb.getKeys().size() > 1) {
                    // Cancel any deferred single-key actions for keys participating in this chord
                    for (int k : kb.getKeys()) {
                        this.deferredSinglePress.remove(k);
                    }
                    multiKeyTriggered = true;
                }
                if (kb.getTriggerMode() == TriggerMode.PRESS || kb.getTriggerMode() == TriggerMode.BOTH) {
                    if (kb.getKeys().size() == 1 && kb.getTriggerMode() == TriggerMode.PRESS
                        && isPrefixOfAnyMultiKeyChord(sorted, kb.getKeys().getFirst(), inGui)) {
                        // Defer single-key PRESS action until key release so multi-key chords sharing this leader can fire cleanly
                        this.deferredSinglePress.computeIfAbsent(kb.getKeys().getFirst(), k -> new ArrayList<>()).add(kb);
                    } else {
                        boolean handled = kb.invokeCallback();
                        if (handled && kb.isCancelFurther()) {
                            shouldCancel = true;
                        }
                    }
                }
            } else if (!matchedNow && wasActive) {
                kb.setActive(false);
                if (contextMatches && (kb.getTriggerMode() == TriggerMode.RELEASE || kb.getTriggerMode() == TriggerMode.BOTH)) {
                    boolean handled = kb.invokeCallback();
                    if (handled && kb.isCancelFurther()) {
                        shouldCancel = true;
                    }
                }
            }
        }

        // Fire deferred single-key bindings on key release if no multi-key chord consumed them
        if (!pressed) {
            List<ChordKeybind> deferred = this.deferredSinglePress.remove(normalized);
            if (deferred != null && !deferred.isEmpty()) {
                for (ChordKeybind kb : deferred) {
                    if (kb.getContext().matches(inGui)) {
                        boolean handled = kb.invokeCallback();
                        if (handled && kb.isCancelFurther()) {
                            shouldCancel = true;
                        }
                    }
                }
            }
        }
        return shouldCancel;
    }

    private record SavedBinding(
        List<Integer> keys,
        KeyContext context,
        TriggerMode triggerMode,
        boolean ordered,
        boolean allowExtraKeys,
        boolean cancelFurther
    ) {
        private static SavedBinding fromKeybind(ChordKeybind kb) {
            return new SavedBinding(
                List.copyOf(kb.getKeys()),
                kb.getContext(),
                kb.getTriggerMode(),
                kb.isOrdered(),
                kb.isAllowExtraKeys(),
                kb.isCancelFurther()
            );
        }

        private static SavedBinding fromJson(JsonObject obj) {
            List<Integer> keys = new ArrayList<>();
            if (obj.has("keys") && obj.get("keys").isJsonArray()) {
                for (JsonElement el : obj.getAsJsonArray("keys")) {
                    if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
                        keys.add(el.getAsInt());
                    }
                }
            }
            KeyContext ctx = KeyContext.INGAME;
            if (obj.has("context")) {
                try {
                    ctx = KeyContext.valueOf(obj.get("context").getAsString());
                } catch (IllegalArgumentException ignored) {
                }
            }
            TriggerMode mode = TriggerMode.PRESS;
            if (obj.has("triggerMode")) {
                try {
                    mode = TriggerMode.valueOf(obj.get("triggerMode").getAsString());
                } catch (IllegalArgumentException ignored) {
                }
            }
            boolean ordered = obj.has("ordered") && obj.get("ordered").getAsBoolean();
            boolean allowExtra = obj.has("allowExtraKeys") && obj.get("allowExtraKeys").getAsBoolean();
            boolean cancel = obj.has("cancelFurther") && obj.get("cancelFurther").getAsBoolean();
            return new SavedBinding(keys, ctx, mode, ordered, allowExtra, cancel);
        }

        private JsonObject toJson() {
            JsonObject obj = new JsonObject();
            JsonArray arr = new JsonArray();
            for (int k : this.keys) {
                arr.add(k);
            }
            obj.add("keys", arr);
            obj.addProperty("context", this.context.name());
            obj.addProperty("triggerMode", this.triggerMode.name());
            obj.addProperty("ordered", this.ordered);
            obj.addProperty("allowExtraKeys", this.allowExtraKeys);
            obj.addProperty("cancelFurther", this.cancelFurther);
            return obj;
        }

        private void applyTo(ChordKeybind kb) {
            kb.setKeys(this.keys);
            kb.setContext(this.context);
            kb.setTriggerMode(this.triggerMode);
            kb.setOrdered(this.ordered);
            kb.setAllowExtraKeys(this.allowExtraKeys);
            kb.setCancelFurther(this.cancelFurther);
        }
    }
}
