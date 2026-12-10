package com.kinetibots;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** config/kinetibots.json - created with defaults on first start, reload with /bots reload. */
public final class BotConfig {

    public enum PlayerTargeting { ALWAYS, RETALIATE, NEVER }

    public static final class ClassWeights {
        public int swordsman = 30;
        public int archer = 20;
        public int berserker = 15;
        public int knight = 15;
        public int scout = 20;
    }

    public static final class SkillWeights {
        public int calm = 30;
        public int balanced = 45;
        public int aggro = 20;
        public int demon = 5;
    }

    // ---- targeting
    /** ALWAYS: bots hunt players. RETALIATE: only fight players that hit them. NEVER: ignore players. */
    public PlayerTargeting targetPlayers = PlayerTargeting.ALWAYS;
    public boolean targetOtherBots = true;
    public boolean targetHostileMobs = true;

    // ---- roaming
    /** Bots wander within this many blocks of where they spawned. Keeps them from generating endless chunks. */
    public int roamRadius = 64;
    /** Bots stop chasing a target that leads them further than roamRadius * this from home. */
    public double chaseLeash = 1.6;

    // ---- gear balance
    /** Upper limit on a bot's total armor points. Full iron = 15, full chainmail = 12, full leather = 7. */
    public int maxArmorPoints = 12;
    /** false = no iron swords, axes or armor at all (copper is used instead). */
    public boolean allowIronGear = true;
    /** Bots drop what they carry when they die (like players). */
    public boolean dropLootOnDeath = true;

    // ---- lifecycle
    public boolean respawnOnDeath = true;
    public int respawnDelaySeconds = 30;
    /** Re-roll class and skill on respawn (false keeps them, gear is always re-rolled). */
    public boolean rerollClassOnRespawn = false;
    /** Bring bots back after a server restart. */
    public boolean persistBots = true;
    public int maxBots = 40;
    /** Optional text in front of generated names, e.g. "Bot_" (letters, digits and _ only; names are cut to 16 chars). */
    public String namePrefix = "";

    public ClassWeights classWeights = new ClassWeights();
    public SkillWeights skillWeights = new SkillWeights();

    // ------------------------------------------------------------------

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static BotConfig instance = new BotConfig();

    public static BotConfig get() {
        return instance;
    }

    static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("kinetibots.json");
    }

    public static void load() {
        Path p = path();
        BotConfig loaded = null;
        if (Files.exists(p)) {
            try (Reader r = Files.newBufferedReader(p)) {
                loaded = GSON.fromJson(r, BotConfig.class);
            } catch (Exception e) {
                KinetiBots.LOGGER.error("Could not read {}, using defaults", p, e);
            }
        }
        instance = loaded != null ? loaded : new BotConfig();
        if (instance.classWeights == null) instance.classWeights = new ClassWeights();
        if (instance.skillWeights == null) instance.skillWeights = new SkillWeights();
        if (instance.targetPlayers == null) instance.targetPlayers = PlayerTargeting.ALWAYS;
        if (instance.namePrefix == null) instance.namePrefix = "";
        instance.roamRadius = Math.max(8, instance.roamRadius);
        save(); // writes any new options with their defaults
    }

    static void save() {
        try {
            Files.createDirectories(path().getParent());
            try (Writer w = Files.newBufferedWriter(path())) {
                GSON.toJson(instance, w);
            }
        } catch (Exception e) {
            KinetiBots.LOGGER.error("Could not write {}", path(), e);
        }
    }
}
