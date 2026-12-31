package dev.signalindustries.multiplayer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/** Writes each result at once, because the test also kills the server. Gradle reads the file at the end. */
final class Report {
    static final String FAILED = "FAILED";

    private final Path file;
    private String scenario = "";

    Report(Path file) {
        this.file = file;
    }

    void begin(String scenario) {
        this.scenario = scenario;
        write("       " + scenario);
    }

    void check(String what, Object actual, Object expected) {
        if (Objects.equals(actual, expected)) {
            write("ok     " + scenario + ": " + what);
        } else {
            fail(what + "\n    expected: " + expected + "\n    actual:   " + actual);
        }
    }

    void fail(String what) {
        write(FAILED + " " + scenario + ": " + what);
    }

    private synchronized void write(String line) {
        System.out.println("[multiplayer] " + line);
        try {
            Files.writeString(file, line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
