package dev.signalindustries.client;

import static dev.signalindustries.client.WindowFrame.BAD_COLOR;
import static dev.signalindustries.client.WindowFrame.NOTICE_COLOR;
import static dev.signalindustries.client.WindowFrame.TEXT_COLOR;

import dev.signalindustries.block.SignalDeviceBlock;
import dev.signalindustries.block.TerminalBlockEntity;
import dev.signalindustries.core.scada.Alarm;
import dev.signalindustries.core.scada.AlarmHistory;
import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.scada.Reading;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.scada.Trend;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.LossReaction;
import dev.signalindustries.menu.TerminalMenu;
import dev.signalindustries.network.ConfigureDevicePayload;
import dev.signalindustries.network.ForgetDevicePayload;
import dev.signalindustries.network.ManualSignalPayload;
import dev.signalindustries.network.ModNetworking;
import dev.signalindustries.network.TerminalUpdatePayload.Alarms;
import dev.signalindustries.network.TerminalUpdatePayload.Device;
import dev.signalindustries.network.TerminalUpdatePayload.Plant;
import dev.signalindustries.signal.DeviceChange;
import dev.signalindustries.signal.DeviceSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringUtil;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Shows the plant of a terminal on three pages and sends the player's settings to the server. Everything
 * it shows comes from the server; see {@link TerminalMenu}.
 */
public final class TerminalScreen extends AbstractContainerScreen<TerminalMenu> {
    private enum Page { DASHBOARD, DEVICES, ALARMS }

    private static final String TEXTS = "screen.signal_industries.terminal.";
    private static final int MARGIN = 8;
    private static final int GAP = 4;
    private static final int TOP = 26;
    private static final int LINE = 10;
    private static final int TAB_WIDTH = 82;
    private static final int BOX_HEIGHT = 16;
    private static final int BUTTON_HEIGHT = 18;
    private static final int MAX_DIGITS = 5;

    private static final int DASHBOARD_COLUMNS = 2;
    private static final int DASHBOARD_ROWS = TerminalBlockEntity.MAX_DASHBOARD_SIZE / DASHBOARD_COLUMNS;

    private static final int LIST_TEXT = 0xFFFFFFFF;
    private static final int LIST_FAINT_TEXT = 0xFFA8A8A8;
    private static final int LIST_ALARM = 0xFFFF6B5E;
    private static final int LIST_MANUAL = 0xFFFFB52E;

    private Page page = Page.DASHBOARD;
    /** What the widgets show. Other objects in the menu mean that the server has sent something new. */
    private Plant shownPlant = Plant.UNKNOWN;
    private Alarms shownAlarms = Alarms.NONE;

    /** The selected device as the server knows it, or null. */
    @Nullable
    private Device selected;
    private boolean selectedOnDashboard;
    /** What the player has typed. Survives a change of the page or of the window size. */
    private String name = "";
    private String low = "";
    private String high = "";
    private String manual = "";
    private LossReaction lossReaction = LossReaction.OFF;
    private boolean onDashboard;

    /** The server has not answered the last request yet. */
    private boolean waiting;
    /** What the player has saved with it. */
    private DeviceChange sent = DeviceChange.NOTHING;
    private int ticksUntilNextRequest;
    private int lastReplyNumber;
    /** The last answer, if it was a refusal. */
    @Nullable
    private TerminalMenu.Reply refusal;

    private Button alarmsTab;
    @Nullable
    private TerminalList list;
    /** Null on the other pages. */
    @Nullable
    private DeviceWidgets widgets;

    /** The widgets for the selected device. */
    private record DeviceWidgets(EditBox name, EditBox low, EditBox high, CycleButton<LossReaction> lossReaction,
                                 CycleButton<Boolean> onDashboard, Button save, EditBox manual, Button setManual,
                                 Button setAutomatic, Button forget) {
        /** From top to bottom. */
        List<List<AbstractWidget>> rows() {
            return List.of(List.of(name), List.of(low, high), List.of(lossReaction), List.of(onDashboard, save),
                List.of(manual, setManual, setAutomatic), List.of(forget));
        }
    }

    public TerminalScreen(TerminalMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        lastReplyNumber = menu.replyNumber();
    }

    @Override
    protected void init() {
        imageWidth = Math.min(width - 16, 420);
        imageHeight = Math.min(height - 16, 250);
        super.init();
        list = null;
        widgets = null;

        int x = leftPos + imageWidth - MARGIN - 3 * TAB_WIDTH - 2 * GAP;
        addTab(x, Page.DASHBOARD, text("dashboard"));
        addTab(x + TAB_WIDTH + GAP, Page.DEVICES, text("devices"));
        alarmsTab = addTab(x + 2 * (TAB_WIDTH + GAP), Page.ALARMS, text("alarms"));
        updateAlarmsTab();

        if (page == Page.DEVICES) {
            addDevicePage();
        } else if (page == Page.ALARMS) {
            list = addRenderableWidget(new TerminalList(minecraft, leftPos + MARGIN, topPos + TOP + LINE + 2,
                imageWidth - 2 * MARGIN, imageHeight - TOP - LINE - 2 - MARGIN));
            fillAlarmList();
        }
    }

    private Button addTab(int x, Page target, Component label) {
        Button tab = addRenderableWidget(Button.builder(label, button -> open(target))
            .bounds(x, topPos + 5, TAB_WIDTH, BOX_HEIGHT).build());
        tab.active = page != target;
        return tab;
    }

    private void open(Page target) {
        page = target;
        refusal = null;
        rebuildWidgets();
    }

    private int listWidth() {
        return (imageWidth - 3 * MARGIN) * 9 / 20;
    }

    private void addDevicePage() {
        list = addRenderableWidget(new TerminalList(minecraft, leftPos + MARGIN, topPos + TOP,
            listWidth(), imageHeight - TOP - MARGIN));

        int left = leftPos + 2 * MARGIN + listWidth();
        int width = imageWidth - 3 * MARGIN - listWidth();
        int half = (width - GAP) / 2;
        int third = (width - 2 * GAP) / 3;
        // "Automatic" needs more space than "Set" in the smallest window.
        int setWidth = third - 2 * GAP;
        EditBox nameBox = addBox(left, width, name, text("name"), DeviceSettings.MAX_NAME_LENGTH, value -> name = value);
        EditBox lowBox = addNumberBox(left, half, low, text("low"), value -> low = value);
        EditBox highBox = addNumberBox(left + half + GAP, half, high, text("high"), value -> high = value);
        lowBox.setHint(text("no_limit"));
        highBox.setHint(text("no_limit"));
        CycleButton<LossReaction> lossButton = addRenderableWidget(CycleButton
            .<LossReaction>builder(reaction -> text("without_signal." + reaction.name().toLowerCase(Locale.ROOT)))
            .withValues(LossReaction.values()).withInitialValue(lossReaction)
            .create(left, 0, width, BUTTON_HEIGHT, text("without_signal"), (button, value) -> {
                lossReaction = value;
                updateWidgets();
            }));
        CycleButton<Boolean> dashboardButton = addRenderableWidget(CycleButton.onOffBuilder(onDashboard)
            .create(left, 0, width - third - GAP, BUTTON_HEIGHT, text("on_dashboard"), (button, value) -> {
                onDashboard = value;
                updateWidgets();
            }));
        Button saveButton = addButton(left + width - third, third, text("save"), this::save);
        EditBox manualBox = addNumberBox(left, third, manual, text("manual"), value -> manual = value);
        Button setButton = addButton(left + third + GAP, setWidth, text("manual.set"), this::setManual);
        Button automaticButton = addButton(left + third + setWidth + 2 * GAP, width - third - setWidth - 2 * GAP,
            text("manual.automatic"), () -> sendManual(ManualSignalPayload.AUTOMATIC));
        Button forgetButton = addButton(left, width, text("forget"), this::forget);

        widgets = new DeviceWidgets(nameBox, lowBox, highBox, lossButton, dashboardButton, saveButton, manualBox, setButton,
            automaticButton, forgetButton);
        fillDeviceList();
        updateWidgets();
    }

    /** {@link #arrangeWidgets} moves it to its row. */
    private Button addButton(int x, int width, Component label, Runnable action) {
        return addRenderableWidget(Button.builder(label, button -> action.run()).bounds(x, 0, width, BUTTON_HEIGHT).build());
    }

    /** {@link #arrangeWidgets} moves it to its row. */
    private EditBox addBox(int x, int width, String value, Component label, int maxLength, Consumer<String> listener) {
        EditBox box = addRenderableWidget(new EditBox(font, x, 0, width, BOX_HEIGHT, label));
        box.setMaxLength(maxLength);
        box.setValue(value);
        box.moveCursorToStart(false);
        box.setResponder(newValue -> {
            listener.accept(newValue);
            refusal = null;
            updateWidgets();
        });
        return box;
    }

    private EditBox addNumberBox(int x, int width, String value, Component label, Consumer<String> listener) {
        EditBox box = addBox(x, width, value, label, MAX_DIGITS, listener);
        box.setFilter(text -> text.chars().allMatch(c -> c >= '0' && c <= '9'));
        return box;
    }

    /** Not every device has every setting, so the rows move together. Returns where the last one ends. */
    private int arrangeWidgets() {
        // Four lines of text about the device come first.
        int y = topPos + TOP + 4 * LINE + 2;
        for (List<AbstractWidget> row : widgets.rows()) {
            if (row.stream().noneMatch(widget -> widget.visible)) {
                continue;
            }
            // A box has a label above it, and buttons next to it are a little higher than the box.
            boolean hasBox = row.getFirst() instanceof EditBox;
            y += hasBox ? LINE : 0;
            for (AbstractWidget widget : row) {
                widget.setY(hasBox && !(widget instanceof EditBox) ? y - 1 : y);
            }
            y += (hasBox ? BOX_HEIGHT : BUTTON_HEIGHT) + GAP;
        }
        return y;
    }

    // --- The data of the screen ---

    private void fillDeviceList() {
        List<DeviceRow> rows = new ArrayList<>();
        DeviceRow selectedRow = null;
        for (Device device : menu.plant().devices()) {
            DeviceRow row = new DeviceRow(device);
            rows.add(row);
            if (selected != null && selected.pos() == device.pos()) {
                selectedRow = row;
            }
        }
        list.setRows(rows, selectedRow);
    }

    private void fillAlarmList() {
        List<AlarmHistory.Entry> entries = menu.alarms().entries();
        // The newest one is the most interesting.
        list.setRows(entries.reversed().stream().map(AlarmRow::new).toList(), null);
    }

    private void updateAlarmsTab() {
        int active = menu.alarms().active();
        alarmsTab.setMessage(active == 0 ? text("alarms")
            : text("alarms_active", active).copy().withStyle(style -> style.withColor(LIST_ALARM & 0xFFFFFF)));
    }

    private void select(@Nullable Device device) {
        selected = device;
        selectedOnDashboard = device != null && menu.plant().dashboard().contains(device.pos());
        refusal = null;
        sent = DeviceChange.NOTHING;
        manual = "";
        showSettings();
    }

    /** Replaces what the player has typed by the settings that the device has. */
    private void showSettings() {
        name = selected == null ? "" : selected.name();
        low = selected == null ? "" : limit(selected.low(), AlarmLimits.NONE.low());
        high = selected == null ? "" : limit(selected.high(), AlarmLimits.NONE.high());
        lossReaction = selected == null ? LossReaction.OFF : selected.lossReaction();
        onDashboard = selectedOnDashboard;
        fillWidgets();
    }

    private void fillWidgets() {
        if (widgets != null) {
            fill(widgets.name, name);
            fill(widgets.low, low);
            fill(widgets.high, high);
            fill(widgets.manual, manual);
            widgets.lossReaction.setValue(lossReaction);
            widgets.onDashboard.setValue(onDashboard);
            updateWidgets();
        }
    }

    /** Leaves the cursor where it is if the box has this text already. */
    private static void fill(EditBox box, String text) {
        if (!box.getValue().equals(text)) {
            box.setValue(text);
            box.moveCursorToStart(false);
        }
    }

    /** The server has sent a new list of devices. What the player has changed stays, and the rest follows the server. */
    private void updateSelected() {
        if (selected == null) {
            return;
        }
        DeviceChange typed = changes();
        int index = menu.indexOf(selected.pos());
        if (index < 0) {
            select(null);
            return;
        }
        selected = menu.plant().devices().get(index);
        selectedOnDashboard = menu.plant().dashboard().contains(selected.pos());
        followServer(typed);
    }

    /** @param typed what the player has changed; everything else becomes as the server knows it */
    private void followServer(DeviceChange typed) {
        TerminalMenu.Reply answer = refusal;
        name = typed.name().isPresent() ? name : selected.name();
        low = typed.low().isPresent() ? low : limit(selected.low(), AlarmLimits.NONE.low());
        high = typed.high().isPresent() ? high : limit(selected.high(), AlarmLimits.NONE.high());
        lossReaction = typed.lossReaction().orElse(selected.lossReaction());
        onDashboard = typed.onDashboard().orElse(selectedOnDashboard);
        fillWidgets();
        // The boxes take it for typing, but the player has not read the answer yet.
        refusal = answer;
    }

    /** What is not as the server knows it. */
    private DeviceChange changes() {
        if (selected == null) {
            return DeviceChange.NOTHING;
        }
        return new DeviceChange(
            Optional.of(name).filter(value -> !value.equals(selected.name())),
            Optional.of(number(low, AlarmLimits.NONE.low())).filter(value -> value != selected.low()),
            Optional.of(number(high, AlarmLimits.NONE.high())).filter(value -> value != selected.high()),
            Optional.of(lossReaction).filter(value -> value != selected.lossReaction()),
            Optional.of(onDashboard).filter(value -> value != selectedOnDashboard));
    }

    /** An empty box means that there is no limit. */
    private static String limit(int value, int none) {
        return value == none ? "" : String.valueOf(value);
    }

    /** An empty box stands for this default. Limits of 5 digits always fit into an int. */
    private static int number(String text, int emptyValue) {
        return text.isEmpty() ? emptyValue : Integer.parseInt(text);
    }

    private static boolean isTooLarge(String text) {
        return number(text, 0) > AnalogSignal.MAX_VALUE;
    }

    private boolean hasValidLimits() {
        return AlarmLimits.areValid(number(low, AlarmLimits.NONE.low()), number(high, AlarmLimits.NONE.high()));
    }

    private Reading selectedReading() {
        return selected == null ? Reading.MISSING : menu.reading(selected.pos());
    }

    private void updateWidgets() {
        if (widgets == null) {
            return;
        }
        boolean isConnected = selected != null && menu.isConnected(selected.pos());
        // Controllers have no signal of their own.
        SignalDeviceBlock block = isConnected && selected.type().getBlock() instanceof SignalDeviceBlock type ? type : null;
        widgets.name.visible = isConnected;
        widgets.low.visible = block != null;
        widgets.high.visible = block != null;
        widgets.lossReaction.visible = block != null && block.isReceiver();
        widgets.onDashboard.visible = isConnected;
        widgets.save.visible = isConnected;
        boolean canSend = !waiting && ticksUntilNextRequest == 0;
        widgets.save.active = canSend && !changes().isEmpty() && hasValidLimits();
        widgets.manual.visible = block != null;
        widgets.setManual.visible = block != null;
        widgets.setManual.active = canSend && !manual.isEmpty() && !isTooLarge(manual);
        widgets.setAutomatic.visible = block != null;
        widgets.setAutomatic.active = canSend && selectedReading().isManual();
        widgets.forget.visible = selected != null && !isConnected;
        widgets.forget.active = canSend;
        arrangeWidgets();
    }

    @Override
    protected void containerTick() {
        if (ticksUntilNextRequest > 0) {
            ticksUntilNextRequest--;
        }
        if (menu.plant() != shownPlant) {
            shownPlant = menu.plant();
            updateSelected();
            if (page == Page.DEVICES) {
                fillDeviceList();
            }
        }
        if (menu.replyNumber() != lastReplyNumber) {
            lastReplyNumber = menu.replyNumber();
            waiting = false;
            refusal = menu.reply() == TerminalMenu.Reply.ACCEPTED ? null : menu.reply();
            if (refusal == null && selected != null) {
                // Someone else may have changed it again already, so what is saved is not the player's text any more.
                followServer(changes().without(sent));
            }
            sent = DeviceChange.NOTHING;
        }
        if (menu.alarms() != shownAlarms) {
            shownAlarms = menu.alarms();
            updateAlarmsTab();
            if (page == Page.ALARMS) {
                fillAlarmList();
            }
        }
        updateWidgets();
    }

    // --- Requests ---

    private void save() {
        if (widgets == null || !widgets.save.active) {
            return;
        }
        // As the server will do it, so that the box shows what is saved.
        name = DeviceSettings.correctName(name);
        widgets.name.setValue(name);
        DeviceChange changes = changes();
        if (!changes.isEmpty()) {
            sent = changes;
            send(new ConfigureDevicePayload(menu.containerId, selected.pos(), changes));
        }
    }

    private void forget() {
        send(new ForgetDevicePayload(menu.containerId, selected.pos()));
    }

    private void setManual() {
        if (widgets != null && widgets.setManual.active) {
            sendManual(number(manual, 0));
        }
    }

    private void sendManual(int signal) {
        send(new ManualSignalPayload(menu.containerId, selected.pos(), signal));
    }

    private void send(CustomPacketPayload request) {
        refusal = null;
        waiting = true;
        ticksUntilNextRequest = ModNetworking.TICKS_BETWEEN_REQUESTS;
        ClientPlayNetworking.send(request);
        updateWidgets();
    }

    // --- Texts ---

    private static Component text(String key, Object... arguments) {
        return Component.translatable(TEXTS + key, arguments);
    }

    private static Component nameOf(String name, Block block) {
        return !name.isEmpty() ? Component.literal(name) : block == Blocks.AIR ? text("unknown_device") : block.getName();
    }

    private static Component nameOf(Device device) {
        return nameOf(device.name(), device.type().getBlock());
    }

    private static Component position(long pos) {
        return text("position", BlockPos.getX(pos), BlockPos.getY(pos), BlockPos.getZ(pos));
    }

    private static Component typeOf(Device device) {
        Block block = device.type().getBlock();
        return device.type().hasProperty(SignalDeviceBlock.CHANNEL) ? text("with_channel", block.getName(),
            Component.translatable("color.minecraft." + device.type().getValue(SignalDeviceBlock.CHANNEL).getName()))
            : nameOf("", block);
    }

    private static Component statusOf(Reading reading) {
        if (reading.isManual()) {
            return reading.automaticSignal() == Reading.NO_SIGNAL ? text("status.manual_only")
                : text("status.manual", reading.automaticSignal());
        }
        return text("status." + reading.status().name().toLowerCase(Locale.ROOT));
    }

    private static Component describe(Alarm alarm, int signal) {
        return text("alarm." + alarm.name().toLowerCase(Locale.ROOT), signal);
    }

    /** The status, and the alarm if it says something else. */
    private static Component describe(Reading reading) {
        boolean aboutSignal = reading.alarm() == Alarm.LOW || reading.alarm() == Alarm.HIGH;
        return aboutSignal && reading.signal() != Reading.NO_SIGNAL
            ? statusOf(reading).copy().append(" · ").append(describe(reading.alarm(), reading.signal())) : statusOf(reading);
    }

    /** What a signal stands for, such as a temperature. */
    private static Component meaning(Device device, int signal) {
        return device.type().getBlock() instanceof SignalDeviceBlock block
            ? block.meaning(new AnalogSignal(signal)) : Component.empty();
    }

    private static int channelColor(Device device) {
        return device.type().getOptionalValue(SignalDeviceBlock.CHANNEL).map(DyeColor::getTextureDiffuseColor).orElse(0xFF808080);
    }

    /** Draws a text that ends at the right side, and one in the remaining space on its left. */
    private void drawPair(GuiGraphics graphics, Component left, int leftColor, Component right, int rightColor, int x, int y, int end) {
        int rightStart = end - font.width(right);
        graphics.drawString(font, right, rightStart, y, rightColor, false);
        drawShortened(graphics, left, x, y, rightStart - GAP, leftColor);
    }

    private void drawShortened(GuiGraphics graphics, Component text, int x, int y, int end, int color) {
        FormattedCharSequence line = font.width(text) <= end - x ? text.getVisualOrderText()
            : Component.literal(font.substrByWidth(text, end - x - font.width("…")).getString() + "…").getVisualOrderText();
        graphics.drawString(font, line, x, y, color, false);
    }

    // --- Drawing ---

    /** A new list of devices can arrive between two ticks, so for one frame a row can show a device that is gone. */
    private final class DeviceRow extends TerminalList.Row {
        private final Device device;

        DeviceRow(Device device) {
            this.device = device;
        }

        @Override
        void selected() {
            select(device);
        }

        @Override
        void draw(GuiGraphics graphics, int left, int top, int right) {
            Reading reading = menu.reading(device.pos());
            WindowFrame.drawChannel(graphics, left, top + 1, channelColor(device));
            int color = reading.alarm() != Alarm.NONE ? LIST_ALARM : reading.isManual() ? LIST_MANUAL
                : menu.isConnected(device.pos()) ? LIST_TEXT : LIST_FAINT_TEXT;
            Component value = reading.signal() == Reading.NO_SIGNAL
                ? Component.empty() : Component.literal(String.valueOf(reading.signal()));
            drawPair(graphics, nameOf(device), color, value, color, left + 11, top + 1, right);
        }

        @Override
        public Component getNarration() {
            return TerminalList.narrate(nameOf(device), statusOf(menu.reading(device.pos())));
        }
    }

    private final class AlarmRow extends TerminalList.Row {
        private final AlarmHistory.Entry entry;
        private final Component device;
        private final Component reason;

        AlarmRow(AlarmHistory.Entry entry) {
            this.entry = entry;
            ResourceLocation type = ResourceLocation.tryParse(entry.type());
            this.device = nameOf(entry.name(), type == null ? Blocks.AIR : BuiltInRegistries.BLOCK.get(type));
            this.reason = describe(entry.alarm(), entry.signal());
        }

        @Override
        void draw(GuiGraphics graphics, int left, int top, int right) {
            int width = right - left;
            int color = entry.isActive() ? LIST_ALARM : LIST_TEXT;
            long now = minecraft.level.getGameTime();
            drawShortened(graphics, device, left, top + 1, left + width * COLUMNS[1] / 100 - GAP, color);
            drawShortened(graphics, reason, left + width * COLUMNS[1] / 100, top + 1, left + width * COLUMNS[2] / 100 - GAP, color);
            graphics.drawString(font, duration(now - entry.start()), left + width * COLUMNS[2] / 100, top + 1, color, false);
            graphics.drawString(font, entry.isActive() ? text("duration.active") : duration(entry.end() - entry.start()),
                left + width * COLUMNS[3] / 100, top + 1, color, false);
        }

        private Component duration(long ticks) {
            return Component.literal(StringUtil.formatTickDuration((int) Math.clamp(ticks, 0, Integer.MAX_VALUE),
                minecraft.level.tickRateManager().tickrate()));
        }

        @Override
        public Component getNarration() {
            return TerminalList.narrate(device, reason);
        }
    }

    /** Where the columns of the alarms start, in percent. */
    private static final int[] COLUMNS = {0, 40, 68, 84};

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        WindowFrame.draw(graphics, leftPos, topPos, imageWidth, imageHeight);
    }

    /** Coordinates are relative to the top left corner here. */
    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        drawShortened(graphics, title, MARGIN, 9, imageWidth - MARGIN - 3 * TAB_WIDTH - 3 * GAP, TEXT_COLOR);
        switch (page) {
            case DASHBOARD -> renderDashboard(graphics);
            case DEVICES -> renderDevice(graphics);
            case ALARMS -> renderAlarms(graphics);
        }
    }

    private void renderMessage(GuiGraphics graphics, Component message, int x, int y, int width, int color) {
        for (FormattedCharSequence line : font.split(message, width)) {
            graphics.drawString(font, line, x, y, color, false);
            y += LINE;
        }
    }

    private int tileWidth() {
        return (imageWidth - 2 * MARGIN - (DASHBOARD_COLUMNS - 1) * GAP) / DASHBOARD_COLUMNS;
    }

    private int tileHeight() {
        return (imageHeight - TOP - MARGIN - (DASHBOARD_ROWS - 1) * GAP) / DASHBOARD_ROWS;
    }

    private void renderDashboard(GuiGraphics graphics) {
        Plant plant = menu.plant();
        if (plant.dashboard().isEmpty()) {
            renderMessage(graphics, text(plant.searching() ? "searching" : "dashboard_empty"),
                MARGIN, TOP + 4, imageWidth - 2 * MARGIN, TEXT_COLOR);
            return;
        }
        for (int i = 0; i < plant.dashboard().size(); i++) {
            int index = menu.indexOf(plant.dashboard().get(i));
            renderTile(graphics, plant.devices().get(index), menu.readings().get(index), menu.trends().get(i).samples(),
                MARGIN + i % DASHBOARD_COLUMNS * (tileWidth() + GAP), TOP + i / DASHBOARD_COLUMNS * (tileHeight() + GAP));
        }
    }

    private void renderTile(GuiGraphics graphics, Device device, Reading reading, int[] samples, int left, int top) {
        int right = left + tileWidth();
        int bottom = top + tileHeight();
        graphics.fill(left, top, right, bottom, 0xFF373737);
        graphics.fill(left + 1, top + 1, right - 1, bottom - 1, 0xFFDBDBDB);
        WindowFrame.drawChannel(graphics, left + 4, top + 4, channelColor(device));

        boolean hasSignal = reading.signal() != Reading.NO_SIGNAL;
        int color = colorOf(reading);
        drawPair(graphics, nameOf(device), TEXT_COLOR,
            hasSignal ? Component.literal(String.valueOf(reading.signal())) : Component.empty(), color,
            left + 14, top + 4, right - 4);
        // For a sensor, the meaning says more than that it measures.
        boolean showsMeaning = hasSignal && !reading.isManual()
            && reading.status() != Status.BLOCKED && reading.status() != Status.NO_SIGNAL;
        drawShortened(graphics, showsMeaning ? meaning(device, reading.signal()) : statusOf(reading),
            left + 4, top + 14, right - 4, color);
        // Controllers have no graph.
        if (hasSignal || IntStream.of(samples).anyMatch(sample -> sample != Trend.GAP)) {
            TrendGraph.draw(graphics, left + 4, top + 25, right - left - 8, bottom - top - 29, samples,
                new AlarmLimits(device.low(), device.high()));
        }
    }

    private static int colorOf(Reading reading) {
        return reading.alarm() != Alarm.NONE ? BAD_COLOR : reading.isManual() ? NOTICE_COLOR : TEXT_COLOR;
    }

    private void renderDevice(GuiGraphics graphics) {
        int left = 2 * MARGIN + listWidth();
        int right = imageWidth - MARGIN;
        Plant plant = menu.plant();
        if (selected == null) {
            Component message = plant.searching() ? text("searching") : plant.devices().isEmpty() ? text("no_devices")
                : plant.incomplete() ? text("select").copy().append(" ").append(text("incomplete", TerminalBlockEntity.MAX_DEVICES))
                : text("select");
            renderMessage(graphics, message, left, TOP + 2, right - left, TEXT_COLOR);
            return;
        }

        Reading reading = selectedReading();
        boolean hasSignal = reading.signal() != Reading.NO_SIGNAL;
        int y = TOP + 1;
        drawShortened(graphics, nameOf(selected), left, y, right, TEXT_COLOR);
        drawShortened(graphics, typeOf(selected).copy().append(" · ").append(position(selected.pos())), left, y + LINE, right, 0xFF606060);
        if (hasSignal) {
            drawShortened(graphics, text("meaning", reading.signal(), meaning(selected, reading.signal())),
                left, y + 2 * LINE, right, TEXT_COLOR);
        }
        drawShortened(graphics, describe(reading), left, y + 3 * LINE, right, colorOf(reading));

        for (EditBox box : List.of(widgets.name, widgets.low, widgets.high, widgets.manual)) {
            if (box.visible) {
                graphics.drawString(font, box.getMessage(), box.getX() - leftPos, box.getY() - topPos - LINE + 1, TEXT_COLOR, false);
            }
        }
        int messageY = arrangeWidgets() - topPos;
        Component problem = problem();
        if (problem != null) {
            renderMessage(graphics, problem, left, messageY, right - left, BAD_COLOR);
        } else {
            renderMessage(graphics, meaningOfTypedNumber(), left, messageY, right - left, TEXT_COLOR);
        }
    }

    @Nullable
    private Component problem() {
        if (refusal != null) {
            return text("refused." + refusal.name().toLowerCase(Locale.ROOT), TerminalBlockEntity.MAX_DASHBOARD_SIZE);
        }
        if (isTooLarge(low) || isTooLarge(high) || isTooLarge(manual)) {
            return text("number_invalid", AnalogSignal.MAX_VALUE);
        }
        return hasValidLimits() ? null : text("limits_invalid");
    }

    /** Helps the player to find the right number, for example for a temperature. */
    private Component meaningOfTypedNumber() {
        for (EditBox box : List.of(widgets.low, widgets.high, widgets.manual)) {
            if (box.visible && box.isFocused() && !box.getValue().isEmpty()) {
                int signal = number(box.getValue(), 0);
                return text("meaning", signal, meaning(selected, signal));
            }
        }
        return Component.empty();
    }

    private void renderAlarms(GuiGraphics graphics) {
        if (menu.alarms().entries().isEmpty()) {
            graphics.drawString(font, text("no_alarms"), MARGIN, TOP, TEXT_COLOR, false);
            return;
        }
        // The same as in the rows.
        int left = list.getRowLeft() + 1 - leftPos;
        int width = list.getRowWidth() - 5;
        String[] titles = {"device", "alarm", "ago", "duration"};
        for (int i = 0; i < titles.length; i++) {
            graphics.drawString(font, text("column." + titles[i]), left + width * COLUMNS[i] / 100, TOP, TEXT_COLOR, false);
        }
    }

    // --- Mouse and keyboard ---

    /** A click on a tile of the dashboard opens the settings of its device. */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (page == Page.DASHBOARD) {
            List<Long> dashboard = menu.plant().dashboard();
            for (int i = 0; i < dashboard.size(); i++) {
                if (isHovering(MARGIN + i % DASHBOARD_COLUMNS * (tileWidth() + GAP),
                        TOP + i / DASHBOARD_COLUMNS * (tileHeight() + GAP), tileWidth(), tileHeight(), mouseX, mouseY)) {
                    select(menu.plant().devices().get(menu.indexOf(dashboard.get(i))));
                    open(Page.DEVICES);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** Container screens use dragging only for items and do not pass it on. */
    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return isDragging() && getFocused() != null && getFocused().mouseDragged(mouseX, mouseY, button, dragX, dragY)
            || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        setDragging(false);
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (getFocused() instanceof EditBox box && box.canConsumeInput()) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                if (box == widgets.manual) {
                    setManual();
                } else {
                    save();
                }
                return true;
            }
            // The inventory key is usually a letter, so it must not close a screen in which players type.
            if (minecraft.options.keyInventory.matches(keyCode, scanCode)) {
                box.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
