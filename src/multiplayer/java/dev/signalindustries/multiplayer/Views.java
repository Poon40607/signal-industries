package dev.signalindustries.multiplayer;

import dev.signalindustries.menu.TerminalMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;

/** What the server and the clients have to agree on, as text. Both sides use these methods. */
final class Views {
    private Views() {
    }

    /** Everything that a player can see of the blocks in this area. */
    static String blocks(BlockGetter level, BlockPos from, BlockPos to) {
        StringBuilder result = new StringBuilder();
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            if (!level.getBlockState(pos).isAir()) {
                result.append(pos.toShortString()).append(' ').append(level.getBlockState(pos)).append('\n');
            }
        }
        return result.toString();
    }

    static String plant(TerminalMenu menu) {
        return menu.plant() + "\n" + menu.readings() + "\n" + menu.alarms();
    }
}
