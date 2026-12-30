package dev.signalindustries.client;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** A scrolling list that uses its whole width. Vanilla's lists are made for full-screen menus. */
final class TerminalList extends ObjectSelectionList<TerminalList.Row> {
    static final int ROW_HEIGHT = 13;
    private static final int SCROLL_BAR_WIDTH = 6;

    /** One line of text, drawn by the screen that owns the list. */
    abstract static class Row extends ObjectSelectionList.Entry<Row> {
        abstract void draw(GuiGraphics graphics, int left, int top, int right);

        /** The player has selected this row with the mouse or the keyboard. */
        void selected() {
        }

        @Override
        public final void render(GuiGraphics graphics, int index, int top, int left, int width, int height,
                                 int mouseX, int mouseY, boolean hovered, float partialTick) {
            draw(graphics, left + 1, top + 1, left + width - 4);
        }
    }

    TerminalList(Minecraft minecraft, int left, int top, int width, int height) {
        super(minecraft, width, height, top, ROW_HEIGHT);
        setX(left);
    }

    /** Keeps the scroll position. */
    void setRows(List<? extends Row> rows, @Nullable Row selected) {
        replaceEntries(List.copyOf(rows));
        super.setSelected(selected);
        clampScrollAmount();
    }

    @Override
    public void setSelected(@Nullable Row row) {
        boolean changed = row != getSelected();
        super.setSelected(row);
        if (row != null && changed) {
            row.selected();
        }
    }

    @Override
    public int getRowWidth() {
        return width - SCROLL_BAR_WIDTH - 2;
    }

    @Override
    public int getRowLeft() {
        return getX() + 2;
    }

    @Override
    protected int getScrollbarPosition() {
        return getRight() - SCROLL_BAR_WIDTH;
    }

    /** Around the row. Vanilla draws it in the center of the list, but here the scroll bar has a place of its own. */
    @Override
    protected void renderSelection(GuiGraphics graphics, int top, int rowWidth, int rowHeight, int outerColor, int innerColor) {
        int left = getRowLeft() - 1;
        int right = getRowLeft() + rowWidth;
        graphics.fill(left, top - 2, right, top + rowHeight + 2, outerColor);
        graphics.fill(left + 1, top - 1, right - 1, top + rowHeight + 1, innerColor);
    }

    static Component narrate(Component... parts) {
        return CommonComponents.joinForNarration(parts);
    }
}
