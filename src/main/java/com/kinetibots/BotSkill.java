package com.kinetibots;

import java.util.Locale;
import java.util.Random;

/**
 * How well a bot fights. Ported from KinetiPractice's bot styles and retuned for the modern
 * attack-cooldown combat (bots wait for their swing to charge, like real players).
 */
public enum BotSkill {
    //        reach  charge  react turn   jitter accuracy strafe crit  wtap  shield jumpReset bowErr aggro eatHp
    CALM    (2.55, 0.75, 12, 12.0F, 4.0F, 0.70, 0.15, 0.05, false, 0.25, 0.00, 3.5, 12, 8.0F),
    BALANCED(2.80, 0.88,  8, 18.0F, 2.5F, 0.82, 0.30, 0.25, true,  0.45, 0.15, 2.2, 16, 10.0F),
    AGGRO   (2.95, 0.93,  5, 24.0F, 1.6F, 0.90, 0.45, 0.45, true,  0.65, 0.35, 1.4, 20, 11.0F),
    DEMON   (3.00, 0.97,  3, 30.0F, 0.9F, 0.95, 0.55, 0.65, true,  0.80, 0.55, 0.8, 24, 12.0F);

    /** Max eye-to-hitbox distance it will swing at (vanilla limit is 3.0). */
    public final double reach;
    /** Attack-cooldown fraction it waits for before swinging. */
    public final float charge;
    /** Ticks before it reacts to a newly spotted target. */
    public final int reactionTicks;
    /** Max degrees it can turn per tick. */
    public final float turnSpeed;
    /** Aim noise in degrees. */
    public final float aimJitter;
    /** Chance a swing in range actually connects (the rest are whiffs). */
    public final double accuracy;
    public final double strafe;
    /** Chance it jumps for a critical hit when its swing is ready. */
    public final double critChance;
    /** Releases sprint after a hit to get sprint knockback on the next one. */
    public final boolean wTap;
    /** How readily it raises a shield between swings. */
    public final double shieldUse;
    /** Chance to jump right after being hit (reduces knockback). */
    public final double jumpReset;
    /** Bow aim noise in degrees. */
    public final double bowError;
    /** Base distance it notices targets from. */
    public final int aggroRange;
    /** Health it tries to eat or retreat at. */
    public final float eatAtHealth;

    BotSkill(double reach, float charge, int reactionTicks, float turnSpeed, float aimJitter, double accuracy,
             double strafe, double critChance, boolean wTap, double shieldUse, double jumpReset, double bowError,
             int aggroRange, float eatAtHealth) {
        this.reach = reach;
        this.charge = charge;
        this.reactionTicks = reactionTicks;
        this.turnSpeed = turnSpeed;
        this.aimJitter = aimJitter;
        this.accuracy = accuracy;
        this.strafe = strafe;
        this.critChance = critChance;
        this.wTap = wTap;
        this.shieldUse = shieldUse;
        this.jumpReset = jumpReset;
        this.bowError = bowError;
        this.aggroRange = aggroRange;
        this.eatAtHealth = eatAtHealth;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static BotSkill parse(String raw) {
        if (raw == null) return null;
        String low = raw.toLowerCase(Locale.ROOT);
        if (low.startsWith("calm") || low.startsWith("easy")) return CALM;
        if (low.startsWith("bal") || low.startsWith("normal") || low.startsWith("medium")) return BALANCED;
        if (low.startsWith("aggro") || low.startsWith("agro") || low.startsWith("hard")) return AGGRO;
        if (low.startsWith("demon") || low.startsWith("expert") || low.startsWith("insane")) return DEMON;
        return null;
    }

    /** Random skill using the weights from the config. */
    public static BotSkill random(Random r) {
        BotConfig c = BotConfig.get();
        int[] w = {c.skillWeights.calm, c.skillWeights.balanced, c.skillWeights.aggro, c.skillWeights.demon};
        return values()[BotClass.weighted(r, w)];
    }
}
