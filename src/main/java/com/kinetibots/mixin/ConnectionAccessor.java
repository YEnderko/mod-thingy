package com.kinetibots.mixin;

import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the fake connection hold an open (embedded) channel so the bot counts as "connected". */
@Mixin(Connection.class)
public interface ConnectionAccessor {
    @Accessor("channel")
    void kinetibots$setChannel(Channel channel);
}
