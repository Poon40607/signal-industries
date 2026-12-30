package dev.signalindustries.signal;

/** A part that has to do something regularly, and must notice when it does not. */
public interface TimedPart extends SignalPart {
    /** Called every {@link LevelSignals#TIMEOUT_TICKS}. */
    void checkTimeout();
}
