package dev.signalindustries.multiplayer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/** Forwards connections to the test server and can make them slow, like a player far away. */
final class Relay {
    static final int PORT = 25600;

    private record Piece(byte[] bytes, long due) {
    }

    /** In milliseconds and for each direction. */
    private volatile int delay;
    /** Up to this much is added to the delay, differently for each piece. */
    private volatile int unevenness;

    void setDelay(int delay, int unevenness) {
        this.delay = delay;
        this.unevenness = unevenness;
    }

    void start() throws IOException {
        ServerSocket server = new ServerSocket(PORT, 10, InetAddress.getLoopbackAddress());
        startThread(() -> {
            while (true) {
                Socket client = server.accept();
                try {
                    Socket target = new Socket(InetAddress.getLoopbackAddress(), TestClient.SERVER_PORT);
                    client.setTcpNoDelay(true);
                    target.setTcpNoDelay(true);
                    forward(client, target);
                    forward(target, client);
                } catch (IOException e) {
                    // The server is not running. The client sees a closed connection.
                    client.close();
                }
            }
        });
    }

    private void forward(Socket from, Socket to) {
        BlockingQueue<Piece> pieces = new LinkedBlockingQueue<>();
        Random random = new Random(1);
        startThread(() -> {
            try (from) {
                InputStream in = from.getInputStream();
                byte[] buffer = new byte[1 << 16];
                long lastDue = 0;
                for (int length = in.read(buffer); length >= 0; length = in.read(buffer)) {
                    byte[] bytes = java.util.Arrays.copyOf(buffer, length);
                    // A connection keeps the order, so a late piece also holds up the following ones.
                    lastDue = Math.max(lastDue, System.currentTimeMillis() + delay + (unevenness == 0 ? 0 : random.nextInt(unevenness)));
                    pieces.add(new Piece(bytes, lastDue));
                }
            } catch (IOException e) {
                // Closed by one side.
            }
            pieces.add(new Piece(new byte[0], 0));
        });
        startThread(() -> {
            try (to) {
                OutputStream out = to.getOutputStream();
                for (Piece piece = pieces.take(); piece.bytes.length > 0; piece = pieces.take()) {
                    long wait = piece.due - System.currentTimeMillis();
                    if (wait > 0) {
                        Thread.sleep(wait);
                    }
                    out.write(piece.bytes);
                }
            } catch (IOException e) {
                // Closed by one side.
            }
        });
    }

    private interface Task {
        void run() throws IOException, InterruptedException;
    }

    private static void startThread(Task task) {
        Thread thread = new Thread(() -> {
            try {
                task.run();
            } catch (IOException | InterruptedException e) {
                e.printStackTrace();
            }
        }, "Relay");
        thread.setDaemon(true);
        thread.start();
    }
}
