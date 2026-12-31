package dev.signalindustries.client;

import dev.signalindustries.core.plc.ProgramError;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.jetbrains.annotations.Nullable;

/** Vanilla's text box with line numbers on its left, and a mark at one place in the text. */
final class ProgramEditor extends MultiLineEditBox {
    /** Space for four digits. It lies outside the box, to the left of {@link #getX}. */
    static final int LINE_NUMBER_WIDTH = 26;

    private static final int LINE_NUMBER_COLOR = 0xFF555555;
    private static final int MARK_COLOR = 0xFFFF5555;
    private static final int MARKED_LINE_COLOR = 0xFFA00000;

    /** The part of the text in one row of the box. Long lines take several rows. */
    private record Row(int start, int end) {
    }

    private final Font font;
    private final List<Row> rows = new ArrayList<>();
    @Nullable
    private ProgramError mark;

    ProgramEditor(Font font, int x, int y, int width, int height, Component example, Component label,
                  Consumer<String> listener) {
        super(font, x, y, width, height, example, label);
        this.font = font;
        setValueListener(text -> {
            layOut(text);
            listener.accept(text);
        });
        layOut("");
    }

    /** Null removes the mark. */
    void mark(@Nullable ProgramError error) {
        mark = error;
    }

    void scrollToTop() {
        setScrollAmount(0);
    }

    /** Shows another version of the same program, so the lines on the screen should stay where they are. */
    void replace(String text) {
        double scrolled = scrollAmount();
        setValue(text);
        setScrollAmount(scrolled);
    }

    /** Repeats the calculation of the vanilla class, which keeps the result to itself. */
    private void layOut(String text) {
        rows.clear();
        font.getSplitter().splitLines(text, width - totalInnerPadding(), Style.EMPTY, false,
            (style, start, end) -> rows.add(new Row(start, end)));
        if (text.isEmpty() || text.endsWith("\n")) {
            rows.add(new Row(text.length(), text.length()));
        }
    }

    private int top(int row) {
        return getY() + innerPadding() + row * font.lineHeight;
    }

    @Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderContents(graphics, mouseX, mouseY, partialTick);
        String text = getValue();
        if (mark == null || text.isEmpty()) {
            return;
        }
        int start = markedPosition(text);
        int end = start;
        while (end < text.length() && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '_')) {
            end++;
        }
        for (int i = rows.size() - 1; i >= 0; i--) {
            Row row = rows.get(i);
            if (row.start <= start) {
                int x = getX() + innerPadding() + font.width(text.substring(row.start, Math.min(start, row.end)));
                int length = font.width(text.substring(Math.min(start, row.end), Math.clamp(end, Math.min(start, row.end), row.end)));
                graphics.fill(x, top(i) + font.lineHeight - 1, x + Math.max(length, 5), top(i) + font.lineHeight, MARK_COLOR);
                return;
            }
        }
    }

    private int markedPosition(String text) {
        int start = 0;
        for (int line = 1; line < mark.line(); line++) {
            start = text.indexOf('\n', start) + 1;
        }
        return Math.min(start + mark.column() - 1, text.length());
    }

    /** Unlike the contents, this is drawn without scrolling. */
    @Override
    protected void renderDecorations(GuiGraphics graphics) {
        super.renderDecorations(graphics);
        String text = getValue();
        graphics.enableScissor(getX() - LINE_NUMBER_WIDTH, getY() + 1, getX(), getY() + height - 1);
        int line = 0;
        for (int i = 0; i < rows.size(); i++) {
            int start = rows.get(i).start;
            if (start > 0 && text.charAt(start - 1) != '\n') {
                continue;
            }
            line++;
            int y = top(i) - (int) scrollAmount();
            if (y > getY() - font.lineHeight && y < getY() + height) {
                String number = String.valueOf(line);
                boolean marked = mark != null && mark.line() == line;
                graphics.drawString(font, number, getX() - 3 - font.width(number), y,
                    marked ? MARKED_LINE_COLOR : LINE_NUMBER_COLOR, false);
            }
        }
        graphics.disableScissor();
    }
}
