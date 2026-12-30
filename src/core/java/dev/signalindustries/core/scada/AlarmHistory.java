package dev.signalindustries.core.scada;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The active alarms, and the most recent alarms whether they are active or not. */
public final class AlarmHistory {
    public static final int MAX_ENTRIES = 100;

    /**
     * @param device a number that identifies it
     * @param type of the device, as an id
     * @param name that a player gave to the device, or an empty text. It is kept here because the device
     *     can be gone when someone reads the history.
     * @param signal when the alarm started
     * @param end {@link #ACTIVE} until the alarm ends
     */
    public record Entry(long device, String type, String name, Alarm alarm, int signal, long start, long end) {
        public static final long ACTIVE = -1;

        public boolean isActive() {
            return end == ACTIVE;
        }
    }

    /** The oldest one comes first. */
    private final List<Entry> entries = new ArrayList<>();
    /** By device. An active alarm can be missing in the entries if many others have followed. */
    private final Map<Long, Entry> active = new HashMap<>();

    /** Adds an alarm from saved data. The oldest one has to come first. */
    public void restore(Entry entry) {
        if (entry.isActive()) {
            // Damaged data can contain two active alarms of one device.
            end(entry.device, entry.start);
            active.put(entry.device, entry);
        }
        add(entry);
    }

    private void add(Entry entry) {
        if (entries.size() == MAX_ENTRIES) {
            entries.removeFirst();
        }
        entries.add(entry);
    }

    /** {@link Alarm#NONE} if the device has no active alarm. */
    public Alarm active(long device) {
        Entry entry = active.get(device);
        return entry == null ? Alarm.NONE : entry.alarm;
    }

    public Set<Long> devicesWithActiveAlarm() {
        return Collections.unmodifiableSet(active.keySet());
    }

    /** Ends the active alarm of this device, if it has one, and starts this one. */
    public void start(long device, String type, String name, Alarm alarm, int signal, long time) {
        end(device, time);
        Entry entry = new Entry(device, type, name, alarm, signal, time, Entry.ACTIVE);
        active.put(device, entry);
        add(entry);
    }

    /** Does nothing if the device has no active alarm. */
    public void end(long device, long time) {
        Entry entry = active.remove(device);
        int index = entry == null ? -1 : entries.lastIndexOf(entry);
        if (index >= 0) {
            entries.set(index, new Entry(device, entry.type, entry.name, entry.alarm, entry.signal, entry.start, time));
        }
    }

    /** The oldest one comes first. */
    public List<Entry> entries() {
        return Collections.unmodifiableList(entries);
    }
}
