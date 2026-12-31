package dev.signalindustries.client;

import static dev.signalindustries.client.WindowFrame.BAD_COLOR;
import static dev.signalindustries.client.WindowFrame.GOOD_COLOR;
import static dev.signalindustries.client.WindowFrame.NOTICE_COLOR;
import static dev.signalindustries.client.WindowFrame.TEXT_COLOR;

import dev.signalindustries.core.plc.Channels;
import dev.signalindustries.core.plc.Program;
import dev.signalindustries.core.plc.ProgramError;
import dev.signalindustries.core.plc.ProgramException;
import dev.signalindustries.menu.ControllerMenu;
import dev.signalindustries.network.ApplyProgramPayload;
import dev.signalindustries.network.ModNetworking;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.DyeColor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Edits the program of a controller and shows its signals.
 *
 * <p>The text is checked while the player types, by the same code that the server uses. The server
 * checks it again and decides.
 */
public final class ControllerScreen extends AbstractContainerScreen<ControllerMenu> {
    private static final String TEXTS = "screen.signal_industries.controller.";
    private static final int MARGIN = 8;
    private static final int SIGNALS_WIDTH = 92;
    private static final int SCROLL_BAR_WIDTH = 8;
    private static final int ROW_HEIGHT = 9;
    private static final int GAP = 4;
    /** Together, the buttons fill the smallest window. */
    private static final int LOAD_WIDTH = 108;
    private static final int APPLY_WIDTH = 92;
    private static final int CLOSE_WIDTH = 80;
    /** In spaces, for the Tab key. */
    private static final int INDENT = 2;

    /** The text in the editor. Survives a change of the window size, which creates a new editor. */
    private String text;
    /** What is wrong with the text in the editor. */
    @Nullable
    private ProgramError mistake;

    /** The text from which the player has started, so everything else in the editor was typed. */
    private String original;
    /** The program of the controller that this screen shows. Another one in the menu is new. */
    private ControllerMenu.Version shown;
    /** Null if the text of that program is empty or has a mistake. */
    @Nullable
    private Program shownProgram;
    /** The inputs and outputs of that program. */
    private List<Program.Connection> connections;
    /** Someone else has changed the program, and the player has to choose between both texts. */
    private boolean conflict;

    /** The text that the server has not answered yet. */
    @Nullable
    private String sent;
    private int ticksUntilNextRequest;
    private int lastReplyNumber;
    /** The last answer, if it was a refusal and the player has not typed since. */
    @Nullable
    private ControllerMenu.Reply refusal;

    private ProgramEditor editor;
    private Button applyButton;
    private Button loadButton;
    private Button overwriteButton;

    public ControllerScreen(ControllerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        text = menu.program().source();
        original = text;
        show(menu.program());
        lastReplyNumber = menu.replyNumber();
    }

    @Override
    protected void init() {
        imageWidth = Math.min(width - 16, 420);
        imageHeight = Math.min(height - 16, 250);
        super.init();
        int x = leftPos + MARGIN + ProgramEditor.LINE_NUMBER_WIDTH;
        int right = leftPos + imageWidth - MARGIN - SIGNALS_WIDTH - MARGIN - SCROLL_BAR_WIDTH;
        boolean firstTime = editor == null;
        editor = new ProgramEditor(font, x, topPos + 19, right - x, imageHeight - 19 - 52,
            text("example"), text("program"), this::textChanged);
        editor.setValue(text);
        if (firstTime) {
            editor.scrollToTop();
        }
        addRenderableWidget(editor);

        int buttonY = topPos + imageHeight - MARGIN - 20;
        int buttonX = leftPos + imageWidth - MARGIN - CLOSE_WIDTH;
        addButton(buttonX, buttonY, CLOSE_WIDTH, "close", this::onClose);
        buttonX -= GAP + APPLY_WIDTH;
        applyButton = addButton(buttonX, buttonY, APPLY_WIDTH, "apply", this::apply);
        overwriteButton = addButton(buttonX, buttonY, APPLY_WIDTH, "overwrite", this::send);
        loadButton = addButton(buttonX - GAP - LOAD_WIDTH, buttonY, LOAD_WIDTH, "load", this::loadShown);
        // The example is visible only while the empty editor has no focus.
        if (!text.isEmpty()) {
            setFocused(editor);
        }
        updateButtons();
    }

    private Button addButton(int x, int y, int width, String label, Runnable action) {
        return addRenderableWidget(Button.builder(text(label), button -> action.run()).bounds(x, y, width, 20).build());
    }

    private void textChanged(String newText) {
        if (!newText.equals(text)) {
            refusal = null;
        }
        text = newText;
        mistake = null;
        if (!text.isBlank()) {
            try {
                Program.compile(text);
            } catch (ProgramException e) {
                mistake = e.error();
            }
        }
    }

    private void show(ControllerMenu.Version program) {
        shown = program;
        shownProgram = null;
        connections = new ArrayList<>();
        try {
            shownProgram = Program.compile(program.source());
            connections.addAll(shownProgram.inputs());
            connections.addAll(shownProgram.outputs());
        } catch (ProgramException e) {
            // Such a program does not run, so it has no signals.
        }
    }

    /** Someone else has changed the program. The player's text stays unless there is nothing new in it. */
    private void follow(ControllerMenu.Version program) {
        show(program);
        if (text.equals(original) || text.equals(program.source())) {
            loadShown();
        } else {
            // It can also be the player's own program, while the player already goes on typing.
            conflict = !program.source().equals(original);
        }
    }

    private void loadShown() {
        original = shown.source();
        conflict = false;
        refusal = null;
        if (!text.equals(original)) {
            editor.replace(original);
        }
    }

    /** Never replaces the program of someone else. There is a button of its own for that. */
    private void apply() {
        if (!conflict) {
            send();
        }
    }

    private void send() {
        if (!canSend()) {
            return;
        }
        sent = text;
        refusal = null;
        ticksUntilNextRequest = ModNetworking.TICKS_BETWEEN_REQUESTS;
        ClientPlayNetworking.send(new ApplyProgramPayload(menu.containerId, shown.revision(), text));
        updateButtons();
    }

    private boolean canSend() {
        return mistake == null && sent == null && ticksUntilNextRequest == 0;
    }

    private void updateButtons() {
        applyButton.visible = !conflict;
        applyButton.active = canSend();
        overwriteButton.visible = conflict;
        overwriteButton.active = canSend();
        loadButton.visible = conflict;
        loadButton.active = sent == null;
    }

    private boolean isChanged() {
        return !text.equals(original) && !text.equals(sent);
    }

    @Override
    protected void containerTick() {
        if (ticksUntilNextRequest > 0) {
            ticksUntilNextRequest--;
        }
        // The server sends its answer before the program, even if someone else has changed it again meanwhile.
        if (menu.replyNumber() != lastReplyNumber) {
            lastReplyNumber = menu.replyNumber();
            if (menu.reply() != ControllerMenu.Reply.ACCEPTED) {
                refusal = menu.reply();
            } else if (sent != null) {
                original = sent;
                conflict = false;
            }
            sent = null;
        }
        if (menu.program() != shown) {
            follow(menu.program());
        }
        updateButtons();
        editor.mark(mistake != null || !text.equals(shown.source()) ? mistake : menu.fault().orElse(null));
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        WindowFrame.draw(graphics, leftPos, topPos, imageWidth, imageHeight);
    }

    /** Coordinates are relative to the top left corner here. */
    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, MARGIN, 7, TEXT_COLOR, false);
        renderSignals(graphics);
        int y = imageHeight - 48;
        for (FormattedCharSequence row : font.split(message(), imageWidth - 2 * MARGIN).stream().limit(2).toList()) {
            graphics.drawString(font, row, MARGIN, y, messageColor(), false);
            y += ROW_HEIGHT;
        }
    }

    private void renderSignals(GuiGraphics graphics) {
        int left = imageWidth - MARGIN - SIGNALS_WIDTH;
        int right = imageWidth - MARGIN;
        graphics.drawString(font, text("signals"), left, 7, TEXT_COLOR, false);
        int y = 20;
        for (Program.Connection connection : connections) {
            WindowFrame.drawChannel(graphics, left, y, DyeColor.byId(connection.channel()).getTextureDiffuseColor());
            String value = menu.hasSignal(connection.channel()) ? String.valueOf(menu.signal(connection.channel())) : "–";
            int valueLeft = right - font.width(value);
            graphics.drawString(font, value, valueLeft, y, TEXT_COLOR, false);
            graphics.drawString(font, font.plainSubstrByWidth(connection.name(), valueLeft - left - 13), left + 10, y,
                TEXT_COLOR, false);
            y += ROW_HEIGHT;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int row = (mouseY - topPos - 20) / ROW_HEIGHT;
        if (mouseY >= topPos + 20 && row < connections.size()
                && mouseX >= leftPos + imageWidth - MARGIN - SIGNALS_WIDTH && mouseX < leftPos + imageWidth - MARGIN) {
            Program.Connection connection = connections.get(row);
            graphics.renderTooltip(font, text("connection", connection.name(), colorName(connection)), mouseX, mouseY);
        }
    }

    private Component message() {
        if (conflict && sent == null) {
            return text("conflict");
        }
        if (mistake != null) {
            return describe(mistake);
        }
        if (refusal != null) {
            return text("refused." + refusal.name().toLowerCase(Locale.ROOT));
        }
        if (sent != null) {
            return text("sent");
        }
        if (isChanged()) {
            return text("changed");
        }
        return menu.fault().map(fault -> (Component) text("fault", describe(fault)))
            .orElseGet(() -> text("status." + menu.status().getSerializedName(), missingChannels()));
    }

    /** The colors for which the program waits. */
    private Component missingChannels() {
        List<Component> colors = new ArrayList<>();
        if (shownProgram != null) {
            List<Program.Connection> inputs = shownProgram.inputs();
            for (int i = 0; i < inputs.size(); i++) {
                if (shownProgram.needs(i) && !menu.hasSignal(inputs.get(i).channel())) {
                    colors.add(colorName(inputs.get(i)));
                }
            }
        }
        return ComponentUtils.formatList(colors, Component.literal(", "));
    }

    private static Component colorName(Program.Connection connection) {
        return Component.translatable("color.minecraft." + Channels.NAMES.get(connection.channel()));
    }

    private int messageColor() {
        if (conflict && sent == null || mistake != null || refusal != null) {
            return BAD_COLOR;
        }
        if (sent != null || isChanged()) {
            return TEXT_COLOR;
        }
        return switch (menu.status()) {
            case EMPTY -> TEXT_COLOR;
            case RUNNING -> GOOD_COLOR;
            case STOPPED -> BAD_COLOR;
            case WAITING -> NOTICE_COLOR;
        };
    }

    private static Component describe(ProgramError error) {
        Component what = Component.translatable(
            "program_error.signal_industries." + error.kind().name().toLowerCase(Locale.ROOT), error.details().toArray());
        return Component.translatable("program_error.signal_industries.position", error.line(), error.column(), what);
    }

    private static Component text(String key, Object... arguments) {
        return Component.translatable(TEXTS + key, arguments);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_S && hasControlDown() && !hasShiftDown() && !hasAltDown()) {
            apply();
            return true;
        }
        // Shift+Tab still leaves the editor.
        if (keyCode == GLFW.GLFW_KEY_TAB && editor.isFocused() && !hasShiftDown()) {
            for (int i = 0; i < INDENT; i++) {
                editor.charTyped(' ', modifiers);
            }
            return true;
        }
        // The inventory key is usually a letter, so it must not close a screen in which players type.
        if (minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            if (editor.isFocused()) {
                editor.keyPressed(keyCode, scanCode, modifiers);
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** The player goes on typing after a click on "Save and Run", so the buttons must not keep the focus. */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        if (getFocused() instanceof Button) {
            setFocused(editor);
        }
        return handled;
    }

    /** Container screens use dragging only for items and do not pass it on. */
    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return isDragging() && editor.isFocused() && editor.mouseDragged(mouseX, mouseY, button, dragX, dragY)
            || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        setDragging(false);
        editor.mouseReleased(mouseX, mouseY, button);
        return super.mouseReleased(mouseX, mouseY, button);
    }

    /** Asks before it throws away what the player has typed. */
    @Override
    public void onClose() {
        if (!isChanged()) {
            super.onClose();
            return;
        }
        minecraft.setScreen(new ConfirmScreen(discard -> {
            if (discard) {
                super.onClose();
            } else {
                minecraft.setScreen(this);
            }
        }, text("discard.title"), text("discard.question"), text("discard.yes"), text("discard.no")));
    }
}
