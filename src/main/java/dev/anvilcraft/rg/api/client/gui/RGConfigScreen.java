package dev.anvilcraft.rg.api.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.anvilcraft.rg.RollingGate;
import dev.anvilcraft.rg.api.RGRule;
import dev.anvilcraft.rg.api.client.ClientRGRuleManager;
import dev.anvilcraft.rg.api.client.RGColorUtil;
import dev.anvilcraft.rg.api.client.keybind.ChordKeybind;
import dev.anvilcraft.rg.api.client.keybind.RGKeybindManager;
import dev.anvilcraft.rg.client.RollingGateClient;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Tabbed client configuration GUI screen for all registered {@code @RGClientRules}
 * namespaces and {@link RGKeybindManager} chord hotkeys.
 * <p>
 * Addon mods can register this screen automatically in one line:
 * <pre>{@code
 * RGConfigScreen.registerForMod(modContainer, MyMod.MODID);
 * }</pre>
 */
public class RGConfigScreen extends Screen {
    private static final String TAB_ALL = "__all__";
    private static final String TAB_HOTKEYS = "__hotkeys__";

    private static final int HEADER_HEIGHT = 36;
    private static final int TAB_ROW_HEIGHT = 24;
    private static final int FOOTER_HEIGHT = 32;
    private static final int ROW_HEIGHT = 26;

    private final @Nullable Screen parent;
    private final List<String> namespaces;
    private String selectedNamespace;
    private String selectedTab = TAB_ALL;
    private String searchQuery = "";
    private int scrollOffset = 0;
    private int tabBarHeight = 26;
    private int modBtnX = 0;

    private @Nullable EditBox searchBox;
    private @Nullable ChordKeybind capturingKeybind;
    private final LinkedHashSet<Integer> capturedKeys = new LinkedHashSet<>();
    private final List<RowLabel> visibleLabels = new ArrayList<>();
    private int totalContentHeight = 0;

    public RGConfigScreen(@Nullable Screen parent, @Nullable String initialNamespace) {
        super(Component.translatableWithFallback("rolling_gate.configuration.title", "Rolling Gate Settings"));
        this.parent = parent;
        this.namespaces = collectNamespaces(initialNamespace);
        if (initialNamespace != null && this.namespaces.contains(initialNamespace)) {
            this.selectedNamespace = initialNamespace;
        } else if (!this.namespaces.isEmpty()) {
            this.selectedNamespace = this.namespaces.getFirst();
        } else {
            this.selectedNamespace = RollingGate.MODID;
        }
    }

    /**
     * Registers {@link RGConfigScreen} as the NeoForge {@link IConfigScreenFactory} for an addon mod.
     */
    public static void registerForMod(@NotNull ModContainer modContainer, @NotNull String namespace) {
        modContainer.registerExtensionPoint(
            IConfigScreenFactory.class,
            (container, parent) -> new RGConfigScreen(parent, namespace)
        );
    }

    /**
     * Creates a config screen showing all registered namespaces.
     */
    public static @NotNull RGConfigScreen openAll(@Nullable Screen parent) {
        return new RGConfigScreen(parent, null);
    }

    /**
     * Creates a config screen focused on a specific namespace.
     */
    public static @NotNull RGConfigScreen openNamespace(@Nullable Screen parent, @NotNull String namespace) {
        return new RGConfigScreen(parent, namespace);
    }

    private static List<String> collectNamespaces(@Nullable String initial) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (initial != null && !initial.isBlank()) {
            set.add(initial);
        }
        set.addAll(RollingGateClient.CLIENT_RULE_MANAGER.getNamespaces());
        set.addAll(RGKeybindManager.getInstance().getNamespaces());
        if (set.isEmpty()) {
            set.add(RollingGate.MODID);
        }
        return new ArrayList<>(set);
    }

    @Override
    protected void init() {
        this.rebuildLayout();
    }

    private void rebuildLayout() {
        int prevCursor = this.searchBox != null ? this.searchBox.getCursorPosition() : this.searchQuery.length();
        boolean wasSearchFocused = this.searchBox != null && this.getFocused() == this.searchBox;

        this.clearWidgets();
        this.visibleLabels.clear();

        int contentWidth = Math.min(620, this.width - 28);
        int left = (this.width - contentWidth) / 2;

        // Top bar: namespace switcher + search bar
        int searchWidth = Math.min(180, Math.max(96, contentWidth / 3));
        int searchX = left + contentWidth - searchWidth;
        this.searchBox = new EditBox(this.font, searchX, 8, searchWidth, 20, Component.translatableWithFallback("rolling_gate.gui.search", "Search..."));
        this.searchBox.setHint(Component.translatableWithFallback("rolling_gate.gui.search", "Search...").withStyle(ChatFormatting.DARK_GRAY));
        this.searchBox.setValue(this.searchQuery);
        this.searchBox.setCursorPosition(Math.min(prevCursor, this.searchQuery.length()));
        this.searchBox.setHighlightPos(this.searchBox.getCursorPosition());
        this.searchBox.setResponder(val -> {
            if (!Objects.equals(this.searchQuery, val)) {
                this.searchQuery = val;
                this.scrollOffset = 0;
                this.rebuildLayout();
                if (this.searchBox != null) {
                    this.setFocused(this.searchBox);
                }
            }
        });
        this.addRenderableWidget(this.searchBox);
        if (wasSearchFocused) {
            this.setFocused(this.searchBox);
        }

        this.modBtnX = searchX;
        if (this.namespaces.size() > 1) {
            String modDisplayName = resolveModDisplayName(this.selectedNamespace);
            int maxNsW = Math.max(84, contentWidth - searchWidth - 110);
            int nsBtnWidth = Math.min(150, maxNsW);
            this.modBtnX = searchX - nsBtnWidth - 6;
            String suffix = " ▾";
            String clippedMod = this.font.plainSubstrByWidth(modDisplayName, Math.max(24, nsBtnWidth - 12 - this.font.width(suffix))) + suffix;
            Button nsBtn = Button.builder(
                Component.literal(clippedMod),
                b -> {
                    int nextIdx = (this.namespaces.indexOf(this.selectedNamespace) + 1) % this.namespaces.size();
                    this.selectedNamespace = this.namespaces.get(nextIdx);
                    this.selectedTab = TAB_ALL;
                    this.scrollOffset = 0;
                    this.rebuildLayout();
                }
            ).bounds(this.modBtnX, 8, nsBtnWidth, 20)
                .tooltip(Tooltip.create(Component.translatableWithFallback(
                    "rolling_gate.gui.switch_mod_tooltip",
                    "%s (%s)\nClick to switch mod",
                    modDisplayName,
                    this.selectedNamespace
                )))
                .build();
            this.addRenderableWidget(nsBtn);
        }

        // Category tab bar (wraps cleanly across rows so Hotkeys and all categories are always visible)
        List<String> tabs = new ArrayList<>();
        tabs.add(TAB_ALL);
        tabs.addAll(RollingGateClient.CLIENT_RULE_MANAGER.getCategoriesForNamespace(this.selectedNamespace));
        tabs.add(TAB_HOTKEYS);
        if (!tabs.contains(this.selectedTab)) {
            this.selectedTab = TAB_ALL;
        }

        int tabX = left;
        int tabY = HEADER_HEIGHT + 3;
        int tabRows = 1;
        for (String tab : tabs) {
            Component label = formatTabLabel(tab);
            int tabW = Math.min(contentWidth, Math.max(46, this.font.width(label) + 14));
            if (tabX > left && tabX + tabW > left + contentWidth) {
                tabX = left;
                tabY += TAB_ROW_HEIGHT;
                tabRows++;
            }
            boolean isSelected = tab.equals(this.selectedTab);
            Button tabBtn = Button.builder(
                isSelected ? label.copy().withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD) : label,
                b -> {
                    this.stopCapturing(false);
                    this.selectedTab = tab;
                    this.scrollOffset = 0;
                    this.rebuildLayout();
                }
            ).bounds(tabX, tabY, tabW, 20).build();
            tabBtn.active = !isSelected;
            this.addRenderableWidget(tabBtn);
            tabX += tabW + 4;
        }
        this.tabBarHeight = tabRows * TAB_ROW_HEIGHT + 2;

        // Content rows
        int listTop = HEADER_HEIGHT + this.tabBarHeight + 6;
        int listBottom = this.height - FOOTER_HEIGHT - 6;
        int visibleHeight = Math.max(ROW_HEIGHT, listBottom - listTop);

        if (TAB_HOTKEYS.equals(this.selectedTab)) {
            buildHotkeyRows(left, contentWidth, listTop, listBottom, visibleHeight);
        } else {
            buildRuleRows(left, contentWidth, listTop, listBottom, visibleHeight);
        }

        // Footer buttons
        int footerY = this.height - 26;
        this.addRenderableWidget(Button.builder(
            Component.translatableWithFallback("rolling_gate.gui.reset_tab", "Reset Tab"),
            b -> this.resetCurrentTab()
        ).bounds(left, footerY, 96, 20).build());

        this.addRenderableWidget(Button.builder(
            CommonComponents.GUI_DONE,
            b -> this.onClose()
        ).bounds(left + contentWidth - 96, footerY, 96, 20).build());
    }

    private static String resolveModDisplayName(@NotNull String namespace) {
        return ModList.get().getModContainerById(namespace)
            .map(c -> c.getModInfo().getDisplayName())
            .orElse(namespace);
    }

    private void buildRuleRows(int left, int contentWidth, int listTop, int listBottom, int visibleHeight) {
        List<RGRule<?>> rules = getFilteredRules();
        this.totalContentHeight = rules.size() * ROW_HEIGHT;
        int maxScroll = Math.max(0, this.totalContentHeight - visibleHeight);
        this.scrollOffset = Math.clamp(this.scrollOffset, 0, maxScroll);

        int resetW = 46;
        int controlW = Math.min(180, Math.max(120, contentWidth / 3));
        int resetX = left + contentWidth - resetW;
        int controlX = resetX - controlW - 6;

        for (int i = 0; i < rules.size(); i++) {
            int rowY = listTop + i * ROW_HEIGHT - this.scrollOffset;
            if (rowY < listTop || rowY + 20 > listBottom) {
                continue;
            }
            RGRule<?> rule = rules.get(i);
            Component nameComp = Component.translatableWithFallback(rule.getNameTranslationKey(), rule.name());
            Component descComp = Component.translatableWithFallback(rule.getDescriptionTranslationKey(), "");
            String defaultDisplay = formatRuleValueForDisplay(rule, rule.defaultValue());
            Component defaultLine = Component.translatableWithFallback(
                "rolling_gate.gui.default_value",
                "Default: %s",
                defaultDisplay
            );
            Component tooltipComp = descComp.getString().isEmpty()
                ? defaultLine
                : descComp.copy().append(Component.literal("\n")).append(defaultLine);
            Tooltip tooltip = Tooltip.create(tooltipComp);

            Integer swatchColor = null;
            if (rule.codec().clazz() == String.class) {
                swatchColor = RGColorUtil.tryParseArgb(String.valueOf(rule.getValue()));
            }
            this.visibleLabels.add(new RowLabel(nameComp, left + 4, rowY + 6, controlX - left - 12, swatchColor, controlX - 22, rowY + 2));

            boolean isDefault = Objects.equals(rule.getValue(), rule.defaultValue());
            Button resetBtn = Button.builder(
                Component.translatableWithFallback("rolling_gate.gui.reset", "Reset"),
                b -> {
                    RollingGateClient.CLIENT_RULE_MANAGER.resetRule(rule);
                    this.rebuildLayout();
                }
            ).bounds(resetX, rowY, resetW, 20).build();
            resetBtn.active = !isDefault;

            addRuleControl(rule, controlX, rowY, controlW, tooltip, resetBtn);
            this.addRenderableWidget(resetBtn);
        }
    }

    @SuppressWarnings("unchecked")
    private void addRuleControl(RGRule<?> rule, int x, int y, int width, Tooltip tooltip, Button resetBtn) {
        Class<?> type = rule.codec().clazz();
        ClientRGRuleManager manager = RollingGateClient.CLIENT_RULE_MANAGER;

        if (type == Boolean.class) {
            RGRule<Boolean> boolRule = (RGRule<Boolean>) rule;
            boolean current = Boolean.TRUE.equals(boolRule.getValue());
            Component label = Component.translatableWithFallback(
                current ? "rolling_gate.gui.state.on" : "rolling_gate.gui.state.off",
                current ? "ON" : "OFF"
            ).withStyle(style -> style.withColor(current ? 0xFF55FF55 : 0xFFFF6B6B));
            Button toggle = Button.builder(label, b -> {
                manager.setRuleValue(boolRule, !current);
                this.rebuildLayout();
            }).bounds(x, y, width, 20).tooltip(tooltip).build();
            this.addRenderableWidget(toggle);
        } else if (List.class.isAssignableFrom(type)) {
            RGRule<List<String>> listRule = (RGRule<List<String>>) rule;
            List<String> current = listRule.getValue();
            int count = current != null ? current.size() : 0;
            Button editBtn = Button.builder(
                Component.translatableWithFallback("rolling_gate.gui.edit_list", "Edit List (%s)", count),
                b -> {
                    if (this.minecraft != null) {
                        this.minecraft.gui.setScreen(new RGStringListEditorScreen(this, listRule));
                    }
                }
            ).bounds(x, y, width, 20).tooltip(tooltip).build();
            this.addRenderableWidget(editBtn);
        } else if (rule.onlyAllowed() || (rule.allowed().length > 0 && type != Boolean.class)) {
            String[] allowed = rule.allowed();
            String currentStr = rule.codec().forceEncode(rule.getValue());
            Component displayComp = formatEnumValue(rule, currentStr != null ? currentStr : "");
            Button cycleBtn = Button.builder(
                displayComp.copy().withStyle(ChatFormatting.AQUA),
                b -> {
                    if (allowed.length == 0) return;
                    int idx = 0;
                    for (int i = 0; i < allowed.length; i++) {
                        if (allowed[i].equals(currentStr)) {
                            idx = (i + 1) % allowed.length;
                            break;
                        }
                    }
                    try {
                        rule.setFieldValue(allowed[idx]);
                        manager.onRuleChange(rule, null, rule.getValue());
                    } catch (Exception ignored) {
                    }
                    this.rebuildLayout();
                }
            ).bounds(x, y, width, 20).tooltip(tooltip).build();
            this.addRenderableWidget(cycleBtn);
        } else if (Number.class.isAssignableFrom(type) && hasFiniteRange(rule)) {
            double min = ((Number) RGRule.getRuleMin(rule.min(), rule.codec())).doubleValue();
            double max = ((Number) RGRule.getRuleMax(rule.max(), rule.codec())).doubleValue();
            double cur = ((Number) rule.getValue()).doubleValue();
            double normalized = max > min ? Math.clamp((cur - min) / (max - min), 0.0, 1.0) : 0.0;
            boolean integral = type == Integer.class || type == Long.class || type == Short.class || type == Byte.class;

            AbstractSliderButton slider = new AbstractSliderButton(x, y, width, 20, Component.empty(), normalized) {
                {
                    this.updateMessage();
                }

                @Override
                protected void updateMessage() {
                    double mapped = min + this.value * (max - min);
                    String text = integral ? String.valueOf(Math.round(mapped)) : String.format(Locale.ROOT, "%.2f", mapped);
                    this.setMessage(Component.literal(text));
                }

                @Override
                protected void applyValue() {
                    double mapped = min + this.value * (max - min);
                    String encoded = integral ? String.valueOf(Math.round(mapped)) : String.format(Locale.ROOT, "%.4f", mapped);
                    try {
                        rule.setFieldValue(encoded);
                        manager.onRuleChange(rule, null, rule.getValue());
                        resetBtn.active = !Objects.equals(rule.getValue(), rule.defaultValue());
                    } catch (Exception ignored) {
                    }
                }
            };
            slider.setTooltip(tooltip);
            this.addRenderableWidget(slider);
        } else {
            EditBox box = new EditBox(this.font, x, y, width, 20, Component.literal(rule.name()));
            box.setMaxLength(512);
            String currentStr = rule.codec().forceEncode(rule.getValue());
            box.setValue(currentStr != null ? currentStr : "");
            box.setTooltip(tooltip);
            box.setResponder(val -> {
                try {
                    rule.setFieldValue(val);
                    manager.onRuleChange(rule, null, rule.getValue());
                    box.setTextColor(0xFFE0E0E0);
                    resetBtn.active = !Objects.equals(rule.getValue(), rule.defaultValue());
                } catch (Exception e) {
                    box.setTextColor(0xFFF87171);
                }
            });
            this.addRenderableWidget(box);
        }
    }

    private void buildHotkeyRows(int left, int contentWidth, int listTop, int listBottom, int visibleHeight) {
        List<ChordKeybind> keybinds = getFilteredKeybinds();
        this.totalContentHeight = keybinds.size() * ROW_HEIGHT;
        int maxScroll = Math.max(0, this.totalContentHeight - visibleHeight);
        this.scrollOffset = Math.clamp(this.scrollOffset, 0, maxScroll);

        int resetW = 46;
        int ctxW = 58;
        int bindW = Math.min(150, Math.max(100, contentWidth / 4));
        int resetX = left + contentWidth - resetW;
        int ctxX = resetX - ctxW - 4;
        int bindX = ctxX - bindW - 4;

        for (int i = 0; i < keybinds.size(); i++) {
            int rowY = listTop + i * ROW_HEIGHT - this.scrollOffset;
            if (rowY < listTop || rowY + 20 > listBottom) {
                continue;
            }
            ChordKeybind kb = keybinds.get(i);
            this.visibleLabels.add(new RowLabel(kb.getDisplayName(), left + 4, rowY + 6, bindX - left - 10, null, 0, 0));

            boolean isCapturingThis = kb == this.capturingKeybind;
            Component bindLabel = isCapturingThis
                ? (this.capturedKeys.isEmpty()
                    ? Component.translatableWithFallback("rolling_gate.gui.hotkey.capturing", "> Press keys... <")
                    : Component.literal(formatKeyList(this.capturedKeys)))
                    .withStyle(ChatFormatting.YELLOW)
                : Component.literal(kb.getKeysDisplayString())
                    .withStyle(kb.isUnbound() ? ChatFormatting.GRAY : ChatFormatting.WHITE);

            Button bindBtn = Button.builder(bindLabel, b -> {
                if (this.capturingKeybind == kb) {
                    this.stopCapturing(true);
                } else {
                    this.startCapturing(kb);
                }
            }).bounds(bindX, rowY, bindW, 20)
                .tooltip(Tooltip.create(Component.translatableWithFallback(
                    "rolling_gate.gui.hotkey.tooltip",
                    "Click to record a key chord.\nESC: cancel  Backspace/Delete: clear\nEnter or click again: save\nID: %s",
                    kb.getId()
                )))
                .build();
            this.addRenderableWidget(bindBtn);

            String ctxKey = "rolling_gate.gui.hotkey.context." + kb.getContext().name().toLowerCase(Locale.ROOT);
            Button ctxBtn = Button.builder(
                Component.translatableWithFallback(ctxKey, kb.getContext().name()).withStyle(ChatFormatting.AQUA),
                b -> {
                    kb.setContext(kb.getContext().next());
                    RGKeybindManager.getInstance().save();
                    this.rebuildLayout();
                }
            ).bounds(ctxX, rowY, ctxW, 20)
                .tooltip(Tooltip.create(Component.translatableWithFallback(
                    "rolling_gate.gui.hotkey.context_tooltip",
                    "Trigger context: INGAME / GUI / ANY"
                )))
                .build();
            this.addRenderableWidget(ctxBtn);

            Button resetBtn = Button.builder(
                Component.translatableWithFallback("rolling_gate.gui.reset", "Reset"),
                b -> {
                    if (this.capturingKeybind == kb) {
                        this.stopCapturing(false);
                    }
                    kb.resetToDefault();
                    RGKeybindManager.getInstance().save();
                    this.rebuildLayout();
                }
            ).bounds(resetX, rowY, resetW, 20).build();
            resetBtn.active = kb.isModified();
            this.addRenderableWidget(resetBtn);
        }
    }

    private void startCapturing(@NotNull ChordKeybind kb) {
        this.capturingKeybind = kb;
        this.capturedKeys.clear();
        RGKeybindManager.getInstance().setCapturing(true);
        this.rebuildLayout();
    }

    private void stopCapturing(boolean commit) {
        if (this.capturingKeybind != null) {
            if (commit && !this.capturedKeys.isEmpty()) {
                this.capturingKeybind.setKeys(new ArrayList<>(this.capturedKeys));
                RGKeybindManager.getInstance().save();
            }
            this.capturingKeybind = null;
            this.capturedKeys.clear();
            RGKeybindManager.getInstance().setCapturing(false);
            this.rebuildLayout();
        }
    }

    private void resetCurrentTab() {
        if (TAB_HOTKEYS.equals(this.selectedTab)) {
            this.stopCapturing(false);
            for (ChordKeybind kb : getFilteredKeybinds()) {
                kb.resetToDefault();
            }
            RGKeybindManager.getInstance().save();
        } else {
            for (RGRule<?> rule : getFilteredRules()) {
                RollingGateClient.CLIENT_RULE_MANAGER.resetRule(rule);
            }
        }
        this.rebuildLayout();
    }

    private List<RGRule<?>> getFilteredRules() {
        String q = this.searchQuery.trim().toLowerCase(Locale.ROOT);
        List<RGRule<?>> result = new ArrayList<>();
        for (RGRule<?> rule : RollingGateClient.CLIENT_RULE_MANAGER.getRulesByNamespace(this.selectedNamespace)) {
            if (!TAB_ALL.equals(this.selectedTab)) {
                boolean inCat = false;
                for (String c : rule.categories()) {
                    if (c.equals(this.selectedTab)) {
                        inCat = true;
                        break;
                    }
                }
                if (!inCat) continue;
            }
            if (!q.isEmpty()) {
                String name = Component.translatableWithFallback(rule.getNameTranslationKey(), rule.name()).getString().toLowerCase(Locale.ROOT);
                String desc = Component.translatableWithFallback(rule.getDescriptionTranslationKey(), "").getString().toLowerCase(Locale.ROOT);
                if (!name.contains(q) && !rule.name().toLowerCase(Locale.ROOT).contains(q) && !desc.contains(q)) {
                    continue;
                }
            }
            result.add(rule);
        }
        return result;
    }

    private List<ChordKeybind> getFilteredKeybinds() {
        String q = this.searchQuery.trim().toLowerCase(Locale.ROOT);
        List<ChordKeybind> result = new ArrayList<>();
        for (ChordKeybind kb : RGKeybindManager.getInstance().getKeybindsByNamespace(this.selectedNamespace)) {
            if (!q.isEmpty()) {
                String name = kb.getDisplayName().getString().toLowerCase(Locale.ROOT);
                if (!name.contains(q) && !kb.getId().toLowerCase(Locale.ROOT).contains(q)) {
                    continue;
                }
            }
            result.add(kb);
        }
        return result;
    }

    private static boolean hasFiniteRange(RGRule<?> rule) {
        return !"-inf".equals(rule.min()) && !"inf".equals(rule.max());
    }

    private static Component formatTabLabel(String tab) {
        if (TAB_ALL.equals(tab)) {
            return Component.translatableWithFallback("rolling_gate.gui.tab.all", "All");
        }
        if (TAB_HOTKEYS.equals(tab)) {
            return Component.translatableWithFallback("rolling_gate.gui.tab.hotkeys", "Hotkeys");
        }
        return Component.translatableWithFallback("rolling_gate.category." + tab, tab.toUpperCase(Locale.ROOT));
    }

    private static String formatRuleValueForDisplay(RGRule<?> rule, Object value) {
        if (value instanceof Boolean b) {
            return Component.translatableWithFallback(
                b ? "rolling_gate.gui.state.on" : "rolling_gate.gui.state.off",
                b ? "ON" : "OFF"
            ).getString();
        }
        String raw = String.valueOf(value);
        if (rule.onlyAllowed() || (rule.allowed().length > 0 && rule.codec().clazz() != Boolean.class)) {
            return formatEnumValue(rule, raw).getString();
        }
        return raw;
    }

    private static Component formatEnumValue(RGRule<?> rule, String raw) {
        String key = rule.namespace() + ".enum." + rule.serialize() + "." + raw.toLowerCase(Locale.ROOT);
        return Component.translatableWithFallback(key, raw);
    }

    private static String formatKeyList(LinkedHashSet<Integer> keys) {
        StringBuilder sb = new StringBuilder();
        for (int k : keys) {
            if (!sb.isEmpty()) sb.append(" + ");
            sb.append(ChordKeybind.formatKeyCode(k));
        }
        return sb.toString();
    }

    @Override
    public boolean keyPressed(@NotNull KeyEvent event) {
        if (this.capturingKeybind != null) {
            int key = event.key();
            if (key == InputConstants.KEY_ESCAPE) {
                this.stopCapturing(false);
                return true;
            }
            if (key == InputConstants.KEY_BACKSPACE || key == InputConstants.KEY_DELETE) {
                this.capturingKeybind.clearKeys();
                RGKeybindManager.getInstance().save();
                this.stopCapturing(false);
                return true;
            }
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                this.stopCapturing(true);
                return true;
            }
            this.capturedKeys.add(ChordKeybind.normalizeKeyCode(key));
            this.rebuildLayout();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(@NotNull KeyEvent event) {
        if (this.capturingKeybind != null && !this.capturedKeys.isEmpty()) {
            this.stopCapturing(true);
            return true;
        }
        return super.keyReleased(event);
    }

    @Override
    public boolean mouseClicked(@NotNull MouseButtonEvent event, boolean isDoubleClick) {
        if (this.capturingKeybind != null && event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            this.capturedKeys.add(ChordKeybind.mouseKey(event.button()));
            this.stopCapturing(true);
            return true;
        }
        return super.mouseClicked(event, isDoubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            this.scrollOffset -= (int) (scrollY * ROW_HEIGHT);
            this.rebuildLayout();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void extractRenderState(@NotNull GuiGraphicsExtractor graphics) {
        // Dark translucent backdrop
        graphics.fill(0, 0, this.width, this.height, 0xCC10151E);
        // Header bar
        graphics.fill(0, 0, this.width, HEADER_HEIGHT, 0xEE18202D);
        // Tab bar
        graphics.fill(0, HEADER_HEIGHT, this.width, HEADER_HEIGHT + this.tabBarHeight, 0xDD141B26);
        // Footer bar
        graphics.fill(0, this.height - FOOTER_HEIGHT, this.width, this.height, 0xEE18202D);
        // Dividers
        graphics.fill(0, HEADER_HEIGHT, this.width, HEADER_HEIGHT + 1, 0xFF334155);
        graphics.fill(0, HEADER_HEIGHT + this.tabBarHeight, this.width, HEADER_HEIGHT + this.tabBarHeight + 1, 0xFF334155);
        graphics.fill(0, this.height - FOOTER_HEIGHT, this.width, this.height - FOOTER_HEIGHT + 1, 0xFF334155);

        int contentWidth = Math.min(620, this.width - 28);
        int left = (this.width - contentWidth) / 2;

        // Title (clipped cleanly before mod switcher / search box)
        int maxTitleW = Math.max(40, this.modBtnX - left - 8);
        String clippedTitle = this.font.plainSubstrByWidth(this.title.getString(), maxTitleW);
        graphics.text(this.font, clippedTitle, left, 14, 0xFFF1F5F9, true);

        int listTop = HEADER_HEIGHT + this.tabBarHeight + 6;
        int listBottom = this.height - FOOTER_HEIGHT - 6;

        // Row labels & color swatches clipped inside list viewport
        graphics.enableScissor(left - 2, listTop, left + contentWidth + 2, listBottom);
        for (RowLabel label : this.visibleLabels) {
            String raw = label.text().getString();
            String clipped = this.font.plainSubstrByWidth(raw, Math.max(40, label.maxWidth()));
            graphics.text(this.font, clipped, label.x(), label.y(), 0xFFE2E8F0, false);
            if (label.swatchColor() != null) {
                int sx = label.swatchX();
                int sy = label.swatchY();
                graphics.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xFFCBD5E1);
                graphics.fill(sx, sy, sx + 16, sy + 16, label.swatchColor());
            }
        }
        graphics.disableScissor();

        // Scrollbar indicator
        int visibleHeight = Math.max(1, listBottom - listTop);
        if (this.totalContentHeight > visibleHeight) {
            int barX = left + contentWidth + 4;
            int thumbH = Math.max(18, (int) ((double) visibleHeight * visibleHeight / this.totalContentHeight));
            int maxScroll = Math.max(1, this.totalContentHeight - visibleHeight);
            int thumbY = listTop + (int) ((double) this.scrollOffset / maxScroll * (visibleHeight - thumbH));
            graphics.fill(barX, listTop, barX + 4, listBottom, 0x44334155);
            graphics.fill(barX, thumbY, barX + 4, thumbY + thumbH, 0xCC64748B);
        }

        if (this.visibleLabels.isEmpty()) {
            Component empty = Component.translatableWithFallback("rolling_gate.gui.empty", "No matching entries.");
            graphics.text(this.font, empty, (this.width - this.font.width(empty)) / 2, listTop + 20, 0xFF94A3B8, false);
        }

        super.extractRenderState(graphics);
    }

    @Override
    public void onClose() {
        this.stopCapturing(false);
        RollingGateClient.CLIENT_RULE_MANAGER.saveAllSpecs();
        RGKeybindManager.getInstance().save();
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }

    private record RowLabel(
        Component text,
        int x,
        int y,
        int maxWidth,
        @Nullable Integer swatchColor,
        int swatchX,
        int swatchY
    ) {
    }
}
