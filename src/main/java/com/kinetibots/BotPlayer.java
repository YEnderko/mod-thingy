package com.kinetibots;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * A server-side player with no client behind it. Everyone sees a normal player (skin, name tag,
 * tab list, armor, swings) and it uses the real player rules for movement, combat, eating and bows.
 */
@SuppressWarnings("EntityConstructor")
public class BotPlayer extends ServerPlayer {

    public final BotClass botClass;
    public final BotSkill skill;
    public Vec3 home;
    public final BotBrain brain;

    boolean died = false;
    boolean removedByCommand = false;
    private Vec3 pendingClientMotion;

    BotPlayer(MinecraftServer server, ServerLevel level, GameProfile profile, BotClass botClass, BotSkill skill, Vec3 home) {
        super(server, level, profile, ClientInformation.createDefault());
        this.botClass = botClass;
        this.skill = skill;
        this.home = home;
        this.brain = new BotBrain(this);
    }

    /** Called by the fake connection with the knockback a real client would have applied. */
    public void queueClientMotion(Vec3 motion) {
        this.pendingClientMotion = motion;
    }

    void showAllSkinLayers() {
        this.entityData.set(DATA_PLAYER_MODE_CUSTOMISATION, (byte) 0x7f);
    }

    @Override
    public void tick() {
        MinecraftServer server = this.level().getServer();
        if (server.getTickCount() % 10 == 0) {
            this.connection.resetPosition();
            this.level().getChunkSource().move(this);
        }
        if (pendingClientMotion != null) {
            this.setDeltaMovement(pendingClientMotion);
            pendingClientMotion = null;
        }
        if (!died && this.isAlive()) {
            try {
                brain.tick();
            } catch (RuntimeException e) {
                KinetiBots.LOGGER.warn("Bot {} AI error", getGameProfile().name(), e);
            }
        }
        try {
            super.tick();
            this.doTick();
        } catch (NullPointerException ignored) {
            // same guard Carpet uses for fake players
        }
    }

    @Override
    public void onEquipItem(EquipmentSlot slot, ItemStack previous, ItemStack stack) {
        if (!isUsingItem()) super.onEquipItem(slot, previous, stack);
    }

    @Override
    public void die(DamageSource cause) {
        if (!BotConfig.get().dropLootOnDeath) {
            this.getInventory().clearContent();
        }
        super.die(cause);
        this.died = true;
        this.setHealth(20.0F);
        MinecraftServer server = this.level().getServer();
        server.schedule(new TickTask(server.getTickCount(),
                () -> this.connection.onDisconnect(new DisconnectionDetails(Component.literal("Died")))));
    }

    @Override
    public String getIpAddress() {
        return "127.0.0.1";
    }
}
