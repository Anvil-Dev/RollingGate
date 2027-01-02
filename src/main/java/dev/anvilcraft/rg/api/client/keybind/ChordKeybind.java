package dev.anvilcraft.rg.api.client.keybind;

import com.mojang.blaze3d.platform.InputConstants;
import dev.anvilcraft.rg.RollingGate;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Represents a multi-key chord hotkey supporting keyboard keys, mouse buttons,
 * modifier keys, ordered or unordered matching, extra-key control, and event cancellation.
 */
public final class ChordKeybind {
    private static final int MOUSE_OFFSET = -100;

    private final String id;
    private final String namespace;
    private final String category;
    private final Component displayName;
    private final List<Integer> defaultKeys;

    private List<Integer> keys;
    private KeyContext context;
    private TriggerMode triggerMode;
    private boolean ordered;
    private boolean allowExtraKeys;
    private boolean cancelFurther;
    private @Nullable Predicate<ChordKeybind> callback;
    private boolean active;

    private ChordKeybind(Builder builder) {
        this.id = Objects.requireNonNull(builder.id, "id");
        this.namespace = builder.namespace != null ? builder.namespace : extractNamespace(this.id);
        this.category = builder.category != null ? builder.category : "hotkeys";
        this.displayName = builder.displayName != null
            ? builder.displayName
            : Component.translatableWithFallback(this.namespace + ".keybind." + extractPath(this.id), extractPath(this.id));
        this.defaultKeys = List.copyOf(builder.defaultKeys);
        this.keys = new ArrayList<>(this.defaultKeys);
        this.context = builder.context;
        this.triggerMode = builder.triggerMode;
        this.ordered = builder.ordered;
        this.allowExtraKeys = builder.allowExtraKeys;
        this.cancelFurther = builder.cancelFurther;
        this.callback = builder.callback;
    }

    /**
     * Encodes a mouse button index (e.g. {@link InputConstants#MOUSE_BUTTON_LEFT}) into a chord key code.
     */
    public static int mouseKey(int mouseButton) {
        return MOUSE_OFFSET - mouseButton;
    }

    /**
     * Returns {@code true} if the encoded key code represents a mouse button.
     */
    public static boolean isMouseKey(int keyCode) {
        return keyCode <= MOUSE_OFFSET;
    }

    /**
     * Decodes a mouse button index from an encoded mouse key code.
     */
    public static int toMouseButton(int keyCode) {
        return MOUSE_OFFSET - keyCode;
    }

    /**
     * Converts a key code (keyboard GLFW/InputConstants code or encoded mouse key) to a human-readable label.
     */
    public static @NotNull String formatKeyCode(int keyCode) {
        if (isMouseKey(keyCode)) {
            int button = toMouseButton(keyCode);
            return switch (button) {
                case InputConstants.MOUSE_BUTTON_LEFT -> "Mouse Left";
                case InputConstants.MOUSE_BUTTON_RIGHT -> "Mouse Right";
                case InputConstants.MOUSE_BUTTON_MIDDLE -> "Mouse Middle";
                default -> "Mouse " + (button + 1);
            };
        }
        return switch (keyCode) {
            case InputConstants.KEY_LCONTROL, InputConstants.KEY_RCONTROL -> "Ctrl";
            case InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT -> "Shift";
            case InputConstants.KEY_LALT, InputConstants.KEY_RALT -> "Alt";
            case InputConstants.KEY_LGUI, InputConstants.KEY_RGUI -> "Super";
            default -> {
                InputConstants.Key key = InputConstants.Type.KEYBOARD.getOrCreate(keyCode);
                String text = key.getDisplayName().getString();
                yield text.isEmpty() ? ("Key " + keyCode) : text.toUpperCase();
            }
        };
    }

    /**
     * Normalizes right-hand modifier keys to left-hand equivalents for matching if needed,
     * allowing either Left or Right Ctrl/Shift/Alt to satisfy a modifier chord.
     */
    public static int normalizeKeyCode(int keyCode) {
        return switch (keyCode) {
            case InputConstants.KEY_RCONTROL -> InputConstants.KEY_LCONTROL;
            case InputConstants.KEY_RSHIFT -> InputConstants.KEY_LSHIFT;
            case InputConstants.KEY_RALT -> InputConstants.KEY_LALT;
            case InputConstants.KEY_RGUI -> InputConstants.KEY_LGUI;
            default -> keyCode;
        };
    }

    public static Builder builder(@NotNull String id) {
        return new Builder(id);
    }

    public String getId() {
        return this.id;
    }

    public String getNamespace() {
        return this.namespace;
    }

    public String getCategory() {
        return this.category;
    }

    public Component getDisplayName() {
        return this.displayName;
    }

    public List<Integer> getDefaultKeys() {
        return this.defaultKeys;
    }

    public List<Integer> getKeys() {
        return Collections.unmodifiableList(this.keys);
    }

    public void setKeys(@NotNull List<Integer> newKeys) {
        this.keys = new ArrayList<>(newKeys);
        this.active = false;
    }

    public void clearKeys() {
        this.keys = new ArrayList<>();
        this.active = false;
    }

    public void resetToDefault() {
        this.keys = new ArrayList<>(this.defaultKeys);
        this.active = false;
    }

    public boolean isUnbound() {
        return this.keys.isEmpty();
    }

    public boolean isModified() {
        return !this.keys.equals(this.defaultKeys);
    }

    public KeyContext getContext() {
        return this.context;
    }

    public void setContext(@NotNull KeyContext context) {
        this.context = Objects.requireNonNull(context);
    }

    public TriggerMode getTriggerMode() {
        return this.triggerMode;
    }

    public void setTriggerMode(@NotNull TriggerMode triggerMode) {
        this.triggerMode = Objects.requireNonNull(triggerMode);
    }

    public boolean isOrdered() {
        return this.ordered;
    }

    public void setOrdered(boolean ordered) {
        this.ordered = ordered;
    }

    public boolean isAllowExtraKeys() {
        return this.allowExtraKeys;
    }

    public void setAllowExtraKeys(boolean allowExtraKeys) {
        this.allowExtraKeys = allowExtraKeys;
    }

    public boolean isCancelFurther() {
        return this.cancelFurther;
    }

    public void setCancelFurther(boolean cancelFurther) {
        this.cancelFurther = cancelFurther;
    }

    public boolean isActive() {
        return this.active;
    }

    void setActive(boolean active) {
        this.active = active;
    }

    public void setCallback(@Nullable Predicate<ChordKeybind> callback) {
        this.callback = callback;
    }

    public void setAction(@Nullable Runnable action) {
        this.callback = action == null ? null : kb -> {
            action.run();
            return true;
        };
    }

    /**
     * Evaluates whether the currently held keys (in press order) satisfy this chord.
     */
    public boolean matchesPressed(@NotNull List<Integer> pressedKeysInOrder) {
        if (this.keys.isEmpty() || pressedKeysInOrder.size() < this.keys.size()) {
            return false;
        }
        if (!this.allowExtraKeys && pressedKeysInOrder.size() != this.keys.size()) {
            return false;
        }
        List<Integer> normalizedPressed = new ArrayList<>(pressedKeysInOrder.size());
        for (int k : pressedKeysInOrder) {
            normalizedPressed.add(normalizeKeyCode(k));
        }
        List<Integer> normalizedTarget = new ArrayList<>(this.keys.size());
        for (int k : this.keys) {
            normalizedTarget.add(normalizeKeyCode(k));
        }

        if (this.ordered) {
            int targetIdx = 0;
            for (int pressed : normalizedPressed) {
                if (pressed == normalizedTarget.get(targetIdx)) {
                    targetIdx++;
                    if (targetIdx == normalizedTarget.size()) {
                        return true;
                    }
                }
            }
            return false;
        } else {
            for (int required : normalizedTarget) {
                if (!normalizedPressed.contains(required)) {
                    return false;
                }
            }
            return true;
        }
    }

    boolean invokeCallback() {
        if (this.callback == null) {
            return false;
        }
        return this.callback.test(this);
    }

    public @NotNull String getKeysDisplayString() {
        if (this.keys.isEmpty()) {
            return Component.translatableWithFallback("rolling_gate.gui.hotkey.none", "None").getString();
        }
        return this.keys.stream().map(ChordKeybind::formatKeyCode).collect(Collectors.joining(" + "));
    }

    private static String extractNamespace(String id) {
        int colon = id.indexOf(':');
        return colon > 0 ? id.substring(0, colon) : RollingGate.MODID;
    }

    private static String extractPath(String id) {
        int colon = id.indexOf(':');
        return colon > 0 ? id.substring(colon + 1) : id;
    }

    public static final class Builder {
        private final String id;
        private @Nullable String namespace;
        private @Nullable String category;
        private @Nullable Component displayName;
        private final List<Integer> defaultKeys = new ArrayList<>();
        private KeyContext context = KeyContext.INGAME;
        private TriggerMode triggerMode = TriggerMode.PRESS;
        private boolean ordered = false;
        private boolean allowExtraKeys = false;
        private boolean cancelFurther = false;
        private @Nullable Predicate<ChordKeybind> callback;

        private Builder(String id) {
            this.id = id;
        }

        public Builder namespace(@NotNull String namespace) {
            this.namespace = namespace;
            return this;
        }

        public Builder category(@NotNull String category) {
            this.category = category;
            return this;
        }

        public Builder displayName(@NotNull Component displayName) {
            this.displayName = displayName;
            return this;
        }

        public Builder defaultKeys(int... keys) {
            this.defaultKeys.clear();
            for (int k : keys) {
                this.defaultKeys.add(k);
            }
            return this;
        }

        public Builder defaultKeys(@NotNull List<Integer> keys) {
            this.defaultKeys.clear();
            this.defaultKeys.addAll(keys);
            return this;
        }

        public Builder context(@NotNull KeyContext context) {
            this.context = context;
            return this;
        }

        public Builder triggerMode(@NotNull TriggerMode triggerMode) {
            this.triggerMode = triggerMode;
            return this;
        }

        public Builder ordered(boolean ordered) {
            this.ordered = ordered;
            return this;
        }

        public Builder allowExtraKeys(boolean allowExtraKeys) {
            this.allowExtraKeys = allowExtraKeys;
            return this;
        }

        public Builder cancelFurther(boolean cancelFurther) {
            this.cancelFurther = cancelFurther;
            return this;
        }

        public Builder callback(@NotNull Predicate<ChordKeybind> callback) {
            this.callback = callback;
            return this;
        }

        public Builder onTrigger(@NotNull Runnable action) {
            this.callback = kb -> {
                action.run();
                return true;
            };
            return this;
        }

        public ChordKeybind build() {
            return new ChordKeybind(this);
        }
    }
}
