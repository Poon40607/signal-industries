package dev.signalindustries.multiplayer;

import dev.signalindustries.client.ControllerScreen;
import dev.signalindustries.client.TerminalScreen;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Moves the mouse and types for the player of this client, as the server asks. Everything goes through the same
 * code as for a real player. Runs on the client thread.
 */
final class RemoteControl {
    /** The server also restarts during the test, and its first start takes long. */
    private static final int TICKS_WITHOUT_SERVER = 20 * 240;
    private static final int TICKS_BETWEEN_ATTEMPTS = 20;
    private static final int CREATIVE_HOTBAR_SLOT = 36;

    private final Minecraft client = Minecraft.getInstance();
    private final Relay relay = new Relay();
    private final Queue<TestPackets.Command> commands = new ArrayDeque<>();
    private int ticksWithoutServer;
    /** The client does not come back before. */
    private int ticksUntilReturn;
    private boolean quitting;

    private RemoteControl() {
    }

    static void start() {
        TestPackets.register();
        RemoteControl control = new RemoteControl();
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> control.startRelay());
        ClientPlayNetworking.registerGlobalReceiver(TestPackets.Command.TYPE, (command, context) -> control.commands.add(command));
        ClientTickEvents.END_CLIENT_TICK.register(client -> control.tick());
    }

    /** Only Bob has a slow connection. */
    private void startRelay() {
        if (isBob()) {
            try {
                relay.start();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private boolean isBob() {
        return client.getUser().getName().equals("Bob");
    }

    private void tick() {
        if (client.level == null) {
            commands.clear();
            ticksUntilReturn--;
            if (++ticksWithoutServer > TICKS_WITHOUT_SERVER || quitting) {
                client.stop();
            } else if (ticksUntilReturn <= 0 && ticksWithoutServer % TICKS_BETWEEN_ATTEMPTS == 0) {
                Connecting.connect(client, isBob() ? Relay.PORT : TestClient.SERVER_PORT);
            }
            return;
        }
        ticksWithoutServer = 0;
        while (!commands.isEmpty() && client.level != null) {
            TestPackets.Command command = commands.remove();
            TestPackets.Answer answer;
            try {
                String text = execute(command.words().getFirst(), command.words().subList(1, command.words().size()));
                answer = new TestPackets.Answer(command.id(), true, text);
            } catch (RuntimeException e) {
                answer = new TestPackets.Answer(command.id(), false, e.toString());
            }
            if (client.level != null) {
                ClientPlayNetworking.send(answer);
            }
        }
    }

    private String execute(String name, List<String> words) {
        switch (name) {
            case "click" -> click(words.get(0), position(words, 2), Direction.byName(words.get(1)));
            case "break" -> client.gameMode.startDestroyBlock(position(words, 0), Direction.UP);
            case "blocks" -> {
                return Views.blocks(client.level, position(words, 0), position(words, 3));
            }
            case "screen" -> {
                return screenName();
            }
            case "press" -> press(find(AbstractButton.class, words.getFirst()));
            case "type" -> type(find(EditBox.class, words.get(0)), words.get(1));
            case "read" -> {
                return find(EditBox.class, words.getFirst()).getValue();
            }
            case "label" -> {
                return find(AbstractButton.class, words.getFirst()).getMessage().getString();
            }
            case "active" -> {
                return String.valueOf(find(AbstractButton.class, words.getFirst()).active);
            }
            case "select" -> select(position(words, 0));
            case "write" -> editor().setValue(words.getFirst());
            case "text" -> {
                return editor().getValue();
            }
            case "message" -> {
                return message();
            }
            case "plant" -> {
                return Views.plant(terminal().getMenu());
            }
            case "escape" -> client.screen.onClose();
            case "respawn" -> client.player.respawn();
            case "delay" -> relay.setDelay(Integer.parseInt(words.get(0)), Integer.parseInt(words.get(1)));
            case "leave" -> {
                ticksUntilReturn = Integer.parseInt(words.getFirst());
                client.level.disconnect();
                client.disconnect(new TitleScreen());
            }
            case "quit" -> quitting = true;
            case "screenshot" -> Screenshot.grab(client.gameDirectory, words.getFirst() + ".png", client.getMainRenderTarget(), text -> { });
            case "window" -> {
                client.getWindow().setWindowed(Integer.parseInt(words.get(0)), Integer.parseInt(words.get(1)));
                client.resizeDisplay();
            }
            default -> throw new IllegalArgumentException("Unknown command " + name);
        }
        return "";
    }

    private static BlockPos position(List<String> words, int first) {
        return new BlockPos(Integer.parseInt(words.get(first)), Integer.parseInt(words.get(first + 1)), Integer.parseInt(words.get(first + 2)));
    }

    /** Uses a block with an item from the creative inventory, or with an empty hand. */
    private void click(String item, BlockPos pos, Direction side) {
        ItemStack stack = item.isEmpty() ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(item)));
        client.player.getInventory().selected = 0;
        client.player.getInventory().setItem(0, stack);
        client.gameMode.handleCreativeModeItemAdd(stack, CREATIVE_HOTBAR_SLOT);
        client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(pos).relative(side, 0.5), side, pos, false));
    }

    private String screenName() {
        Screen screen = client.screen;
        return screen == null ? "none" : screen instanceof TerminalScreen ? "terminal" : screen instanceof ControllerScreen ? "controller"
            : screen instanceof DeathScreen ? "death" : screen.getTitle().getString();
    }

    private TerminalScreen terminal() {
        return (TerminalScreen) client.screen;
    }

    private <T extends AbstractWidget> T find(Class<T> type, String label) {
        // "Save" has to find "Save" and not "Save and Run", but "On dashboard" also "On dashboard: OFF".
        Predicate<T> exact = widget -> widget.getMessage().getString().equals(label);
        Predicate<T> start = widget -> widget.getMessage().getString().startsWith(label);
        return List.of(exact, start).stream().flatMap(condition -> client.screen.children().stream()
                .filter(type::isInstance).map(type::cast).filter(widget -> widget.visible).filter(condition))
            .findFirst().orElseThrow(() -> new IllegalStateException("There is no \"" + label + "\" on the screen " + screenName()));
    }

    private void press(AbstractWidget widget) {
        if (!widget.active) {
            throw new IllegalStateException("\"" + widget.getMessage().getString() + "\" is not active");
        }
        press(widget.getX() + 5, widget.getY() + 5);
    }

    private void press(double x, double y) {
        Screen screen = client.screen;
        screen.mouseClicked(x, y, 0);
        screen.mouseReleased(x, y, 0);
    }

    private void type(EditBox box, String text) {
        press(box);
        box.setValue("");
        for (char letter : text.toCharArray()) {
            client.screen.charTyped(letter, 0);
        }
    }

    private void select(BlockPos device) {
        ObjectSelectionList<?> list = client.screen.children().stream().filter(ObjectSelectionList.class::isInstance)
            .map(widget -> (ObjectSelectionList<?>) widget).findFirst().orElseThrow();
        int index = terminal().getMenu().indexOf(device.asLong());
        if (index < 0) {
            throw new IllegalStateException("The device is not in the list");
        }
        int rowHeight = 13;
        press(list.getX() + 30, list.getY() + 4 + index * rowHeight + 5 - list.getScrollAmount());
    }

    private MultiLineEditBox editor() {
        return client.screen.children().stream().filter(MultiLineEditBox.class::isInstance)
            .map(MultiLineEditBox.class::cast).findFirst().orElseThrow();
    }

    /** What the screen says about the last request. Empty if there is nothing to say. */
    private String message() {
        try {
            Method method = client.screen.getClass().getDeclaredMethod(client.screen instanceof TerminalScreen ? "problem" : "message");
            method.setAccessible(true);
            Component message = (Component) method.invoke(client.screen);
            return message == null ? "" : message.getString();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
