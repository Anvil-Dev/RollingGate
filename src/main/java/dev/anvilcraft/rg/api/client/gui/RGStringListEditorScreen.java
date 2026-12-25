package dev.anvilcraft.rg.api.client.gui;

import dev.anvilcraft.rg.api.RGRule;
import dev.anvilcraft.rg.client.RollingGateClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Modal screen for editing a {@code List<String>} client {@link RGRule}.
 */
public class RGStringListEditorScreen extends Screen {
    private static final int ROW_HEIGHT = 24;
    private static final int HEADER_HEIGHT = 36;
    private static final int FOOTER_HEIGHT = 34;

    private final @Nullable Screen parent;
    private final RGRule<List<String>> rule;
    private final List<String> workingCopy;
    private int scrollOffset = 0;

    public RGStringListEditorScreen(@Nullable Screen parent, @NotNull RGRule<List<String>> rule) {
        super(Component.translatableWithFallback(rule.getNameTranslationKey(), rule.name()));
        this.parent = parent;
        this.rule = rule;
        List<String> current = rule.getValue();
        this.workingCopy = new ArrayList<>(current != null ? current : List.of());
    }

    @Override
    protected void init() {
        this.rebuildEntries();
    }

    private void rebuildEntries() {
        this.clearWidgets();

        int contentWidth = Math.min(460, this.width - 40);
        int left = (this.width - contentWidth) / 2;
        int listTop = HEADER_HEIGHT + 6;
        int listBottom = this.height - FOOTER_HEIGHT - 6;
        int visibleHeight = Math.max(ROW_HEIGHT, listBottom - listTop);
        int totalHeight = this.workingCopy.size() * ROW_HEIGHT;
        int maxScroll = Math.max(0, totalHeight - visibleHeight);
        this.scrollOffset = Math.clamp(this.scrollOffset, 0, maxScroll);

        for (int i = 0; i < this.workingCopy.size(); i++) {
            int rowY = listTop + i * ROW_HEIGHT - this.scrollOffset;
            if (rowY + ROW_HEIGHT < listTop || rowY > listBottom - 20) {
                continue;
            }
            final int index = i;
            int boxWidth = contentWidth - 62;
            EditBox box = new EditBox(this.font, left, rowY, boxWidth, 20, Component.literal("Entry " + (i + 1)));
            box.setMaxLength(512);
            box.setValue(this.workingCopy.get(index));
            box.setResponder(val -> this.workingCopy.set(index, val));
            this.addRenderableWidget(box);

            Button removeBtn = Button.builder(Component.literal("X"), b -> {
                this.workingCopy.remove(index);
                this.rebuildEntries();
            }).bounds(left + boxWidth + 4, rowY, 24, 20).build();
            this.addRenderableWidget(removeBtn);

            Button moveUpBtn = Button.builder(Component.literal("^"), b -> {
                if (index > 0) {
                    String moved = this.workingCopy.remove(index);
                    this.workingCopy.add(index - 1, moved);
                    this.rebuildEntries();
                }
            }).bounds(left + boxWidth + 32, rowY, 24, 20).build();
            moveUpBtn.active = index > 0;
            this.addRenderableWidget(moveUpBtn);
        }

        int footerY = this.height - 26;
        int btnWidth = 96;
        int gap = 8;
        int totalBtnWidth = btnWidth * 3 + gap * 2;
        int startX = (this.width - totalBtnWidth) / 2;

        this.addRenderableWidget(Button.builder(
            Component.translatableWithFallback("rolling_gate.gui.list.add", "+ Add"),
            b -> {
                this.workingCopy.add("");
                this.rebuildEntries();
            }
        ).bounds(startX, footerY, btnWidth, 20).build());

        this.addRenderableWidget(Button.builder(
            Component.translatableWithFallback("rolling_gate.gui.reset", "Reset"),
            b -> {
                this.workingCopy.clear();
                List<String> def = this.rule.defaultValue();
                if (def != null) {
                    this.workingCopy.addAll(def);
                }
                this.rebuildEntries();
            }
        ).bounds(startX + btnWidth + gap, footerY, btnWidth, 20).build());

        this.addRenderableWidget(Button.builder(
            CommonComponents.GUI_DONE,
            b -> this.saveAndClose()
        ).bounds(startX + (btnWidth + gap) * 2, footerY, btnWidth, 20).build());
    }

    private void saveAndClose() {
        List<String> cleaned = new ArrayList<>();
        for (String item : this.workingCopy) {
            if (item != null && !item.isBlank()) {
                cleaned.add(item);
            }
        }
        RollingGateClient.CLIENT_RULE_MANAGER.setRuleValue(this.rule, cleaned);
        this.onClose();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            this.scrollOffset -= (int) (scrollY * ROW_HEIGHT);
            this.rebuildEntries();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void extractRenderState(@NotNull GuiGraphicsExtractor graphics) {
        graphics.fill(0, 0, this.width, this.height, 0xCC10151E);
        graphics.fill(0, 0, this.width, HEADER_HEIGHT, 0xEE18202D);
        graphics.fill(0, this.height - FOOTER_HEIGHT, this.width, this.height, 0xEE18202D);
        graphics.fill(0, HEADER_HEIGHT, this.width, HEADER_HEIGHT + 1, 0xFF334155);
        graphics.fill(0, this.height - FOOTER_HEIGHT, this.width, this.height - FOOTER_HEIGHT + 1, 0xFF334155);

        graphics.text(this.font, this.title, (this.width - this.font.width(this.title)) / 2, 13, 0xFFF1F5F9, true);
        if (this.workingCopy.isEmpty()) {
            Component empty = Component.translatableWithFallback("rolling_gate.gui.list.empty", "No entries. Click '+ Add' to add one.");
            graphics.text(this.font, empty, (this.width - this.font.width(empty)) / 2, HEADER_HEIGHT + 24, 0xFF94A3B8, false);
        }
        super.extractRenderState(graphics);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }
}
