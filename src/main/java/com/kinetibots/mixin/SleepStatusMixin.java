package com.kinetibots.mixin;

import com.kinetibots.BotPlayer;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.SleepStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Bots never sleep, so leave them out of the "players sleeping" count (night can still be skipped). */
@Mixin(SleepStatus.class)
public abstract class SleepStatusMixin {
    @ModifyVariable(method = "update", at = @At("HEAD"), argsOnly = true, require = 0)
    private List<ServerPlayer> kinetibots$ignoreBots(List<ServerPlayer> players) {
        return players.stream().filter(p -> !(p instanceof BotPlayer)).toList();
    }
}
