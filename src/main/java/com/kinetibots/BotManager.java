package com.kinetibots;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.mojang.authlib.GameProfile;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import com.kinetibots.net.BotPacketListener;
import com.kinetibots.net.FakeConnection;

/** Keeps track of all bots: spawning, removal, respawning after death and saving across restarts. */
public final class BotManager {

    private static final Map<UUID, BotPlayer> BOTS = new LinkedHashMap<>();
    private static final List<Respawn> RESPAWNS = new ArrayList<>();
    private static final Random RANDOM = new Random();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private record Respawn(String name, BotClass cls, BotSkill skill, ResourceKey<Level> dim, Vec3 home, long atTick) {
    }

    /** What gets written to <world>/kinetibots.json. */
    private static final class Saved {
        String name;
        String botClass;
        String skill;
        String dimension;
        double x, y, z;
        double homeX, homeY, homeZ;
    }

    private BotManager() {
    }

    public static Collection<BotPlayer> all() {
        return Collections.unmodifiableCollection(BOTS.values());
    }

    public static int count() {
        return BOTS.size() + RESPAWNS.size();
    }

    public static BotPlayer byName(String name) {
        for (BotPlayer b : BOTS.values()) if (b.getGameProfile().name().equalsIgnoreCase(name)) return b;
        return null;
    }

    static boolean isNameTaken(String name) {
        if (byName(name) != null) return true;
        for (Respawn r : RESPAWNS) if (r.name.equalsIgnoreCase(name)) return true;
        return false;
    }

    // ------------------------------------------------------------------ spawning

    public static String randomName(MinecraftServer server) {
        return BotNames.generate(server, RANDOM);
    }

    /** Spawns a bot. Throws IllegalArgumentException with a readable message if it can't. */
    public static BotPlayer spawn(MinecraftServer server, ServerLevel level, String name, Vec3 pos, float yaw,
                                  BotClass cls, BotSkill skill, Vec3 home) {
        if (!BotNames.valid(name)) throw new IllegalArgumentException("Names must be 3-16 letters, digits or _");
        if (server.getPlayerList().getPlayerByName(name) != null || byName(name) != null) {
            throw new IllegalArgumentException(name + " is already online");
        }
        if (cls == null) cls = BotClass.random(RANDOM);
        if (skill == null) skill = BotSkill.random(RANDOM);

        GameProfile profile = new GameProfile(UUIDUtil.createOfflinePlayerUUID(name), name);
        BotPlayer bot = new BotPlayer(server, level, profile, cls, skill, home);
        bot.snapTo(pos.x, pos.y, pos.z, yaw, 0.0F);

        FakeConnection connection = new FakeConnection();
        CommonListenerCookie cookie = new CommonListenerCookie(profile, 0, bot.clientInformation(), false);
        server.getPlayerList().placeNewPlayer(connection, bot, cookie);
        bot.connection = new BotPacketListener(server, connection, bot, cookie);
        connection.attach(bot);

        bot.stopRiding();
        bot.teleportTo(level, pos.x, pos.y, pos.z, Set.of(), yaw, 0.0F, true);
        bot.setHealth(20.0F);
        bot.unsetRemoved();
        bot.getAttribute(Attributes.STEP_HEIGHT).setBaseValue(0.6D);
        bot.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        bot.showAllSkinLayers();
        cls.equip(bot, RANDOM);

        server.getPlayerList().broadcastAll(new ClientboundRotateHeadPacket(bot, (byte) (bot.yHeadRot * 256 / 360)), level.dimension());
        server.getPlayerList().broadcastAll(ClientboundEntityPositionSyncPacket.of(bot), level.dimension());

        BOTS.put(bot.getUUID(), bot);
        return bot;
    }

    public static void remove(BotPlayer bot) {
        bot.removedByCommand = true;
        bot.connection.onDisconnect(new DisconnectionDetails(Component.literal("Removed")));
        BOTS.remove(bot.getUUID());
    }

    public static int removeAll() {
        List<BotPlayer> copy = new ArrayList<>(BOTS.values());
        for (BotPlayer b : copy) remove(b);
        int n = copy.size() + RESPAWNS.size();
        RESPAWNS.clear();
        return n;
    }

    // ------------------------------------------------------------------ ticking

    static void tick(MinecraftServer server) {
        BotConfig cfg = BotConfig.get();
        Iterator<BotPlayer> it = BOTS.values().iterator();
        while (it.hasNext()) {
            BotPlayer bot = it.next();
            if (server.getPlayerList().getPlayer(bot.getUUID()) == bot) continue;
            it.remove(); // died, kicked or removed
            if (bot.died && !bot.removedByCommand && cfg.respawnOnDeath) {
                BotClass cls = cfg.rerollClassOnRespawn ? BotClass.random(RANDOM) : bot.botClass;
                BotSkill skill = cfg.rerollClassOnRespawn ? BotSkill.random(RANDOM) : bot.skill;
                RESPAWNS.add(new Respawn(bot.getGameProfile().name(), cls, skill, bot.level().dimension(), bot.home,
                        server.getTickCount() + cfg.respawnDelaySeconds * 20L));
            }
        }

        if (RESPAWNS.isEmpty()) return;
        long now = server.getTickCount();
        Iterator<Respawn> rit = RESPAWNS.iterator();
        List<Respawn> due = new ArrayList<>();
        while (rit.hasNext()) {
            Respawn r = rit.next();
            if (r.atTick <= now) {
                due.add(r);
                rit.remove();
            }
        }
        for (Respawn r : due) {
            ServerLevel level = server.getLevel(r.dim);
            if (level == null) continue;
            Vec3 spot = surface(level, r.home);
            try {
                spawn(server, level, r.name, spot, RANDOM.nextFloat() * 360.0F, r.cls, r.skill, r.home);
            } catch (RuntimeException e) {
                KinetiBots.LOGGER.warn("Could not respawn bot {}: {}", r.name, e.getMessage());
            }
        }
    }

    static Vec3 surface(ServerLevel level, Vec3 at) {
        int x = (int) Math.floor(at.x);
        int z = (int) Math.floor(at.z);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        // Underground homes (caves, bases) keep their own height if it is free
        if (at.y < y - 2 && level.getBlockState(net.minecraft.core.BlockPos.containing(at)).isAir()) return at;
        return new Vec3(x + 0.5D, y, z + 0.5D);
    }

    // ------------------------------------------------------------------ persistence

    private static Path saveFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("kinetibots.json");
    }

    static void onServerStarted(MinecraftServer server) {
        BOTS.clear();
        RESPAWNS.clear();
        if (!BotConfig.get().persistBots) return;
        Path file = saveFile(server);
        if (!Files.exists(file)) return;
        List<Saved> saved;
        try (Reader r = Files.newBufferedReader(file)) {
            saved = GSON.fromJson(r, new TypeToken<List<Saved>>() { }.getType());
        } catch (Exception e) {
            KinetiBots.LOGGER.error("Could not read {}", file, e);
            return;
        }
        if (saved == null) return;
        int n = 0;
        for (Saved s : saved) {
            try {
                ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, Identifier.parse(s.dimension));
                ServerLevel level = server.getLevel(dim);
                if (level == null) continue;
                spawn(server, level, s.name, new Vec3(s.x, s.y, s.z), RANDOM.nextFloat() * 360.0F,
                        BotClass.parse(s.botClass), BotSkill.parse(s.skill), new Vec3(s.homeX, s.homeY, s.homeZ));
                n++;
            } catch (RuntimeException e) {
                KinetiBots.LOGGER.warn("Could not restore bot {}: {}", s.name, e.getMessage());
            }
        }
        KinetiBots.LOGGER.info("Restored {} bots", n);
    }

    static void onServerStopping(MinecraftServer server) {
        if (BotConfig.get().persistBots) {
            List<Saved> out = new ArrayList<>();
            for (BotPlayer b : BOTS.values()) {
                out.add(saved(b.getGameProfile().name(), b.botClass, b.skill, b.level().dimension(), b.position(), b.home));
            }
            for (Respawn r : RESPAWNS) out.add(saved(r.name, r.cls, r.skill, r.dim, r.home, r.home));
            try {
                try (Writer w = Files.newBufferedWriter(saveFile(server))) {
                    GSON.toJson(out, w);
                }
            } catch (Exception e) {
                KinetiBots.LOGGER.error("Could not save bots", e);
            }
        }
        removeAll();
    }

    private static Saved saved(String name, BotClass cls, BotSkill skill, ResourceKey<Level> dim, Vec3 pos, Vec3 home) {
        Saved s = new Saved();
        s.name = name;
        s.botClass = cls.id();
        s.skill = skill.id();
        s.dimension = dim.identifier().toString();
        s.x = pos.x;
        s.y = pos.y;
        s.z = pos.z;
        s.homeX = home.x;
        s.homeY = home.y;
        s.homeZ = home.z;
        return s;
    }
}
