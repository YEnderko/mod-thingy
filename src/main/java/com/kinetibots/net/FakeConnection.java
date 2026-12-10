package com.kinetibots.net;

import com.kinetibots.BotPlayer;
import com.kinetibots.mixin.ConnectionAccessor;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;

/**
 * A connection with nobody on the other end. Packets to the bot are dropped, except that
 * knockback sent to the bot's "client" is captured and applied on its next tick, the same
 * way a real client would apply it.
 */
public final class FakeConnection extends Connection {

    private BotPlayer bot;

    public FakeConnection() {
        super(PacketFlow.SERVERBOUND);
        ((ConnectionAccessor) this).kinetibots$setChannel(new EmbeddedChannel());
    }

    public void attach(BotPlayer bot) {
        this.bot = bot;
    }

    @Override
    public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) {
        // Player attacks send the knockback to the victim's client and then undo it on the server.
        // syncVelocity is only set while the bot's own velocity is being synced.
        if (bot != null && packet instanceof ClientboundSetEntityMotionPacket && bot.syncVelocity) {
            bot.queueClientMotion(bot.getDeltaMovement());
        }
    }

    @Override
    public void setReadOnly() {
    }

    @Override
    public void handleDisconnection() {
    }

    @Override
    public void setListenerForServerboundHandshake(PacketListener packetListener) {
    }

    @Override
    public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocolInfo, T packetListener) {
    }
}
