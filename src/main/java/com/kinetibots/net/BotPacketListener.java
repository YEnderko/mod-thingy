package com.kinetibots.net;

import java.util.Set;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;

/** Game listener for a bot: kicks remove the bot directly, teleports resync chunk tracking. */
public final class BotPacketListener extends ServerGamePacketListenerImpl {

    public BotPacketListener(MinecraftServer server, Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
        super(server, connection, player, cookie);
    }

    @Override
    public void disconnect(Component message) {
        // There is no client to send the kick to, so just remove the bot (also covers /kick).
        onDisconnect(new DisconnectionDetails(message));
    }

    @Override
    public void teleport(PositionMoveRotation positionMoveRotation, Set<Relative> relatives) {
        super.teleport(positionMoveRotation, relatives);
        if (player.level().getPlayerByUUID(player.getUUID()) != null) {
            resetPosition();
            player.level().getChunkSource().move(player);
        }
    }
}
