package dev.anvilcraft.rg.api.client.keybind;

/**
 * Defines when a {@link ChordKeybind} callback should be invoked.
 */
public enum TriggerMode {
    /**
     * Triggers once when all keys in the chord become pressed.
     */
    PRESS,
    /**
     * Triggers once when an active chord is released.
     */
    RELEASE,
    /**
     * Triggers on both press and release edges.
     */
    BOTH;

    public TriggerMode next() {
        TriggerMode[] values = values();
        return values[(this.ordinal() + 1) % values.length];
    }
}
