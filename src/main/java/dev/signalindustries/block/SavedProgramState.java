package dev.signalindustries.block;

import dev.signalindustries.core.plc.ProgramError;
import dev.signalindustries.core.plc.ProgramState;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * Converts the values of a program to Minecraft's data format and back. Reading accepts everything, because
 * {@link dev.signalindustries.core.plc.Program#resume} ignores what is not possible.
 */
final class SavedProgramState {
    private SavedProgramState() {
    }

    static CompoundTag write(ProgramState state) {
        CompoundTag tag = new CompoundTag();
        CompoundTag numbers = new CompoundTag();
        state.numbers().forEach(numbers::putDouble);
        tag.put("numbers", numbers);
        CompoundTag switches = new CompoundTag();
        state.switches().forEach(switches::putBoolean);
        tag.put("switches", switches);
        CompoundTag timers = new CompoundTag();
        state.timers().forEach(timers::putInt);
        tag.put("timers", timers);
        CompoundTag counters = new CompoundTag();
        state.counters().forEach(counters::putBoolean);
        tag.put("counters", counters);
        CompoundTag pids = new CompoundTag();
        state.pids().forEach((name, pid) -> {
            CompoundTag values = new CompoundTag();
            values.putDouble("integral", pid.integral());
            values.putDouble("last", pid.lastValue());
            values.putInt("wait", pid.scansToWait());
            pids.put(name, values);
        });
        tag.put("pids", pids);
        ListTag lost = new ListTag();
        state.lostInputs().stream().sorted().forEach(name -> lost.add(StringTag.valueOf(name)));
        tag.put("lost_inputs", lost);
        state.fault().ifPresent(error -> {
            CompoundTag fault = new CompoundTag();
            fault.putString("kind", error.kind().name());
            fault.putInt("line", error.line());
            fault.putInt("column", error.column());
            tag.put("fault", fault);
        });
        return tag;
    }

    static ProgramState read(CompoundTag tag) {
        Set<String> lost = new HashSet<>();
        for (Tag name : tag.getList("lost_inputs", Tag.TAG_STRING)) {
            lost.add(name.getAsString());
        }
        return new ProgramState(
            readAll(tag, "numbers", CompoundTag::getDouble),
            readAll(tag, "switches", CompoundTag::getBoolean),
            readAll(tag, "timers", CompoundTag::getInt),
            readAll(tag, "counters", CompoundTag::getBoolean),
            readAll(tag, "pids", (pids, name) -> {
                CompoundTag pid = pids.getCompound(name);
                return new ProgramState.Pid(pid.getDouble("integral"),
                    pid.contains("last", Tag.TAG_DOUBLE) ? pid.getDouble("last") : Double.NaN, pid.getInt("wait"));
            }), lost, readFault(tag));
    }

    private static <T> Map<String, T> readAll(CompoundTag tag, String key, BiFunction<CompoundTag, String, T> reader) {
        CompoundTag values = tag.getCompound(key);
        Map<String, T> result = new HashMap<>();
        for (String name : values.getAllKeys()) {
            result.put(name, reader.apply(values, name));
        }
        return result;
    }

    private static Optional<ProgramError> readFault(CompoundTag tag) {
        CompoundTag fault = tag.getCompound("fault");
        for (ProgramError.Kind kind : ProgramError.Kind.values()) {
            if (kind.name().equals(fault.getString("kind"))) {
                return Optional.of(new ProgramError(kind, fault.getInt("line"), fault.getInt("column"), List.of()));
            }
        }
        return Optional.empty();
    }
}
