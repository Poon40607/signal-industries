package dev.signalindustries.multiplayer;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Alice or Bob, as the scenarios see them. Each method waits until the client has done it. */
final class RemotePlayer {
    private static final int SECONDS_TO_ANSWER = 20;
    private static final AtomicInteger NEXT_ID = new AtomicInteger();
    private static final Map<Integer, CompletableFuture<TestPackets.Answer>> OPEN = new ConcurrentHashMap<>();

    private final MinecraftServer server;
    final String name;

    RemotePlayer(MinecraftServer server, String name) {
        this.server = server;
        this.name = name;
    }

    static void receive(TestPackets.Answer answer) {
        CompletableFuture<TestPackets.Answer> open = OPEN.remove(answer.id());
        if (open != null) {
            open.complete(answer);
        }
    }

    /** On the server thread. Null while the player is not here. */
    ServerPlayer player() {
        return server.getPlayerList().getPlayerByName(name);
    }

    String ask(String command, Object... arguments) {
        TestPackets.Answer answer = answerTo(command, arguments);
        if (!answer.done()) {
            throw new IllegalStateException(name + " could not " + command + " " + List.of(arguments) + ": " + answer.text());
        }
        return answer.text();
    }

    /** Whether the player could do it. */
    boolean tries(String command, Object... arguments) {
        return answerTo(command, arguments).done();
    }

    /** For commands after which the client cannot answer. */
    void tell(String command, Object... arguments) {
        send(command, arguments);
    }

    private TestPackets.Answer answerTo(String command, Object... arguments) {
        try {
            return send(command, arguments).get(SECONDS_TO_ANSWER, TimeUnit.SECONDS);
        } catch (TimeoutException | ExecutionException e) {
            throw new IllegalStateException(name + " does not answer to " + command + " " + List.of(arguments), e);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private CompletableFuture<TestPackets.Answer> send(String command, Object... arguments) {
        int id = NEXT_ID.incrementAndGet();
        CompletableFuture<TestPackets.Answer> answer = new CompletableFuture<>();
        OPEN.put(id, answer);
        List<String> words = Stream.concat(Stream.of(command), Stream.of(arguments).flatMap(RemotePlayer::words)).toList();
        server.submit(() -> {
            ServerPlayer player = player();
            if (player == null) {
                answer.completeExceptionally(new IllegalStateException(name + " is not on the server"));
            } else {
                ServerPlayNetworking.send(player, new TestPackets.Command(id, words));
            }
        });
        return answer;
    }

    private static Stream<String> words(Object argument) {
        return argument instanceof BlockPos pos ? Stream.of(pos.getX(), pos.getY(), pos.getZ()).map(String::valueOf)
            : Stream.of(argument.toString());
    }

    /** Uses the upper side of a block. */
    void place(String item, BlockPos below) {
        ask("click", item, Direction.UP.getName(), below);
    }

    void use(BlockPos pos) {
        ask("click", "", Direction.NORTH.getName(), pos);
    }

    void press(String label) {
        ask("press", label);
    }

    void type(String label, String text) {
        ask("type", label, text);
    }

    String screen() {
        return ask("screen");
    }

    String message() {
        return ask("message");
    }
}
