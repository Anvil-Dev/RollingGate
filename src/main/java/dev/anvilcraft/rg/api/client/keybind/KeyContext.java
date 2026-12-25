package dev.anvilcraft.rg.api.client.keybind;

/**
 * Defines in which UI context a {@link ChordKeybind} is allowed to trigger.
 */
public enum KeyContext {
    /**
     * Only triggers when no GUI screen is open (in-game).
     */
    INGAME,
    /**
     * Only triggers when a GUI screen is open.
     */
    GUI,
    /**
     * Triggers regardless of whether a GUI screen is open.
     */
    ANY;

    public boolean matches(boolean inGui) {
        return switch (this) {
            case INGAME -> !inGui;
            case GUI -> inGui;
            case ANY -> true;
        };
    }

    public KeyContext next() {
        KeyContext[] values = values();
        return values[(this.ordinal() + 1) % values.length];
    }
}
