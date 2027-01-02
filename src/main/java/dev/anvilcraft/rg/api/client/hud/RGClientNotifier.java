package dev.anvilcraft.rg.api.client.hud;

import dev.anvilcraft.rg.RollingGate;
import dev.anvilcraft.rg.api.RGRule;
import dev.anvilcraft.rg.api.client.RGColorUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.HudLayer;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

/**
 * Provides action-bar and stacked HUD toast notifications for client rule toggles,
 * hotkeys, and addon feedback (e.g. {@code Freecam: ON}).
 */
public final class RGClientNotifier implements HudLayer {
    public static final Identifier LAYER_ID = RollingGate.id("client_notifications");
    public static final int COLOR_INFO = 0xFF4FA8FF;
    public static final int COLOR_ENABLED = 0xFF4ADE80;
    public static final int COLOR_DISABLED = 0xFFF87171;
    public static final int COLOR_WARNING = 0xFFFBBF24;
    public static final long DEFAULT_DURATION_MS = 2600L;
    private static final long FADE_DURATION_MS = 350L;
    private static final int MAX_TOASTS = 6;

    private static final RGClientNotifier INSTANCE = new RGClientNotifier();
    private final Deque<ToastEntry> toasts = new ArrayDeque<>();

    private RGClientNotifier() {
    }

    public static RGClientNotifier getInstance() {
        return INSTANCE;
    }

    /**
     * Displays a message on the Minecraft action bar.
     */
    public static void actionBar(@NotNull Component message) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.sendOverlayMessage(message);
            }
        });
    }

    /**
     * Displays a plain string on the Minecraft action bar.
     */
    public static void actionBar(@NotNull String text) {
        actionBar(Component.literal(text));
    }

    /**
     * Pushes a stacked HUD toast notification with default info accent color.
     */
    public static void toast(@NotNull Component message) {
        toast(message, COLOR_INFO, DEFAULT_DURATION_MS);
    }

    /**
     * Pushes a stacked HUD toast notification with a custom accent color.
     */
    public static void toast(@NotNull Component message, int accentColor) {
        toast(message, accentColor, DEFAULT_DURATION_MS);
    }

    /**
     * Pushes a stacked HUD toast notification with custom accent color and duration.
     */
    public static void toast(@NotNull Component message, int accentColor, long durationMs) {
        long now = System.currentTimeMillis();
        synchronized (INSTANCE.toasts) {
            INSTANCE.toasts.addFirst(new ToastEntry(message, accentColor, now, Math.max(500L, durationMs)));
            while (INSTANCE.toasts.size() > MAX_TOASTS) {
                INSTANCE.toasts.removeLast();
            }
        }
    }

    /**
     * Shows a stacked HUD toast for a boolean feature toggle (avoids duplicating the message on the action bar).
     */
    public static void notifyToggle(@NotNull Component featureName, boolean enabled) {
        Component state = Component.translatableWithFallback(
            enabled ? "rolling_gate.gui.state.on" : "rolling_gate.gui.state.off",
            enabled ? "ON" : "OFF"
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED);
        Component message = featureName.copy()
            .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
            .append(state);
        toast(message, enabled ? COLOR_ENABLED : COLOR_DISABLED);
    }

    /**
     * Shows a stacked HUD toast for a boolean feature toggle.
     */
    public static void notifyToggle(@NotNull String featureName, boolean enabled) {
        notifyToggle(Component.literal(featureName), enabled);
    }

    /**
     * Shows a formatted notification when a client {@link RGRule} changes value.
     */
    public static void notifyRule(@NotNull RGRule<?> rule, Object newValue) {
        Component ruleName = Component.translatableWithFallback(rule.getNameTranslationKey(), rule.name());
        if (newValue instanceof Boolean enabled) {
            notifyToggle(ruleName, enabled);
            return;
        }
        Component message = ruleName.copy()
            .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
            .append(Component.literal(String.valueOf(newValue)).withStyle(ChatFormatting.AQUA));
        toast(message, COLOR_INFO);
    }

    /**
     * Clears all currently displayed HUD toasts.
     */
    public static void clearToasts() {
        synchronized (INSTANCE.toasts) {
            INSTANCE.toasts.clear();
        }
    }

    @Override
    public void render(@NotNull GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        // When a Screen is open, toasts render cleanly above it via ScreenEvent.Render.Post
        // instead of underneath the screen's background blur and translucent backdrop.
        if (mc.gui != null && mc.gui.screen() != null) {
            return;
        }
        this.renderToasts(graphics);
    }

    public void onScreenRenderPost(@NotNull ScreenEvent.Render.Post event) {
        this.renderToasts(event.getGuiGraphics());
    }

    public void renderToasts(@NotNull GuiGraphicsExtractor graphics) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        long now = System.currentTimeMillis();
        int screenWidth = graphics.guiWidth();
        int screenHeight = graphics.guiHeight();
        int rightMargin = 8;
        int bottomY = screenHeight - 44;

        synchronized (this.toasts) {
            if (this.toasts.isEmpty()) {
                return;
            }
            Iterator<ToastEntry> it = this.toasts.iterator();
            while (it.hasNext()) {
                ToastEntry entry = it.next();
                long elapsed = now - entry.createdAtMs();
                if (elapsed >= entry.durationMs()) {
                    it.remove();
                    continue;
                }
                float alpha = 1.0F;
                long remaining = entry.durationMs() - elapsed;
                if (remaining < FADE_DURATION_MS) {
                    alpha = Math.clamp((float) remaining / (float) FADE_DURATION_MS, 0.0F, 1.0F);
                } else if (elapsed < 150L) {
                    alpha = Math.clamp((float) elapsed / 150.0F, 0.0F, 1.0F);
                }

                int textWidth = font.width(entry.message());
                int boxWidth = textWidth + 16;
                int boxHeight = 18;
                int x = screenWidth - rightMargin - boxWidth;
                int y = bottomY - boxHeight;

                int bgColor = RGColorUtil.withAlpha(0xFF141922, 0.82F * alpha);
                int borderColor = RGColorUtil.withAlpha(0xFF334155, 0.90F * alpha);
                int accentColor = RGColorUtil.withAlpha(entry.accentColor(), alpha);
                int textColor = RGColorUtil.withAlpha(0xFFF1F5F9, alpha);

                graphics.fill(x - 1, y - 1, x + boxWidth + 1, y + boxHeight + 1, borderColor);
                graphics.fill(x, y, x + boxWidth, y + boxHeight, bgColor);
                graphics.fill(x, y, x + 3, y + boxHeight, accentColor);
                graphics.text(font, entry.message(), x + 8, y + 5, textColor, true);

                bottomY = y - 4;
                if (bottomY < 24) {
                    break;
                }
            }
        }
    }

    private record ToastEntry(Component message, int accentColor, long createdAtMs, long durationMs) {
    }
}
