package com.kinetibots;

import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The bot's "hands on the keyboard". Every tick it decides which movement keys to hold, where to
 * look, and whether to click; the real player code then does the actual moving and fighting.
 *
 * Ported from KinetiPractice's BotController:
 *  - smooth, slightly noisy aim that leads a moving target
 *  - real reach (eye to hitbox), misses, waits for the attack cooldown
 *  - W-taps for sprint knockback, jump crits, jump-resets after being hit
 *  - circle strafing, sprint-jumping to chase, stepping/jumping over obstacles
 *  - backing off to heal (eating instead of potting)
 * New for open-world bots:
 *  - roaming around a home point, avoiding drops, lava and fire
 *  - picking fights with hostile mobs / players / other bots, and fighting back when hit
 *  - archers keep their distance and lead their shots with arrow drop, knights block with shields
 */
public final class BotBrain {

    private final BotPlayer bot;
    private final BotSkill skill;
    private final BotClass cls;
    private final Random random = new Random();

    // ---- per-tick outputs
    private float forward;
    private float strafe;
    private boolean jump;
    private boolean sprint;
    private float yaw;
    private float pitch;
    private boolean lookInit = false;

    // ---- targeting
    private LivingEntity target;
    private int scanCooldown = 0;
    private int reaction = 0;
    private Vec3 lastTargetPos = Vec3.ZERO;
    private Vec3 targetVel = Vec3.ZERO;
    private int noSightTicks = 0;

    // ---- combat
    private float chargeGoal = 0.9F;
    private boolean critPending = false;
    private int critTimeout = 0;
    private int wtapTicks = 0;
    private int strafeDir = 1;
    private int strafeTicks = 0;
    private int fleeTicks = 0;
    private boolean jumpNextTick = false;
    private float lastHealth = 20.0F;
    private int bowCooldown = 0;
    private int bowDrawGoal = 22;
    private int shieldTicks = 0;

    private enum Use { NONE, BOW, EAT, SHIELD }

    private Use using = Use.NONE;

    // ---- roaming
    private Vec3 waypoint;
    private int waypointTicks = 0;
    private int idleTicks = 40;
    private boolean wanderSprint = false;
    private Vec3 lastPos;
    private int stuckTicks = 0;
    private float glanceYaw = 0.0F;
    private float glancePitch = 0.0F;
    private int glanceTicks = 0;

    BotBrain(BotPlayer bot) {
        this.bot = bot;
        this.skill = bot.skill;
        this.cls = bot.botClass;
    }

    public LivingEntity target() {
        return target;
    }

    public String status() {
        if (target != null) {
            String n = target.getName().getString();
            return (fleeTicks > 0 ? "retreating from " : "fighting ") + n;
        }
        if (using == Use.EAT) return "eating";
        return idleTicks > 0 ? "idle" : "roaming";
    }

    // ================================================================== main tick

    void tick() {
        forward = 0.0F;
        strafe = 0.0F;
        jump = false;
        sprint = false;
        if (!lookInit) {
            yaw = bot.getYRot();
            pitch = bot.getXRot();
            lookInit = true;
        }
        ServerLevel level = bot.level();

        float hp = bot.getHealth();
        if (hp < lastHealth - 0.01F) onHurt();
        lastHealth = hp;

        if (wtapTicks > 0) wtapTicks--;
        if (bowCooldown > 0) bowCooldown--;
        if (using != Use.NONE && !bot.isUsingItem()) using = Use.NONE;

        if (--scanCooldown <= 0) {
            scanCooldown = 10;
            updateTarget(level);
        }
        if (target != null && !stillValid(target)) clearTarget();

        if (target != null) {
            trackTargetVelocity();
            if (reaction > 0) {
                reaction--;
                Vec3 eye = bot.getEyePosition();
                turnTo(yawTo(target.getX() - eye.x, target.getZ() - eye.z),
                        pitchTo(target.getX() - eye.x, target.getEyeY() - eye.y, target.getZ() - eye.z),
                        skill.turnSpeed * 0.6F, 0.0F);
            } else {
                combat(level);
            }
        } else if (!tryEat(false)) {
            wander(level);
        } else {
            turnTo(yaw, 25.0F, 6.0F, 0.0F);
        }

        if (jumpNextTick) {
            jump = true;
            jumpNextTick = false;
        }
        if (bot.isInWater() || bot.isInLava()) jump = true;
        if (forward > 0.0F && bot.horizontalCollision && bot.onGround()) jump = true;

        // Same rules as a real client: no sprinting backwards, while using an item, or when starving
        if (forward < 0.8F || bot.isUsingItem() || bot.getFoodData().getFoodLevel() <= 6) sprint = false;

        bot.zza = forward;
        bot.xxa = strafe;
        bot.setJumping(jump);
        if (bot.isSprinting() != sprint) bot.setSprinting(sprint);
        bot.setYRot(yaw);
        bot.setXRot(Mth.clamp(pitch, -90.0F, 90.0F));
        bot.setYHeadRot(yaw);
    }

    private void onHurt() {
        scanCooldown = 0; // look for whoever hit us right away
        idleTicks = 0;
        if (bot.onGround() && random.nextDouble() < skill.jumpReset) jumpNextTick = true;
        if (random.nextDouble() < 0.4) {
            strafeDir = strafeDir == 0 ? (random.nextBoolean() ? 1 : -1) : -strafeDir;
            strafeTicks = 20 + random.nextInt(20);
        }
    }

    // ================================================================== targeting

    private void updateTarget(ServerLevel level) {
        LivingEntity attacker = bot.getLastHurtByMob();
        if (attacker != null && attacker != target && canFight(attacker, true)
                && bot.distanceToSqr(attacker) < 24 * 24 && withinLeash(attacker)) {
            setTarget(attacker);
            return;
        }
        if (target != null) return;

        double range = skill.aggroRange;
        AABB box = bot.getBoundingBox().inflate(range, 8.0D, range);
        List<LivingEntity> found = level.getEntitiesOfClass(LivingEntity.class, box, e -> canFight(e, false));
        LivingEntity best = null;
        double bestD = range * range;
        for (LivingEntity e : found) {
            double d = bot.distanceToSqr(e);
            if (d < bestD && withinLeash(e) && bot.hasLineOfSight(e)) {
                best = e;
                bestD = d;
            }
        }
        if (best != null) setTarget(best);
    }

    private boolean canFight(LivingEntity e, boolean retaliation) {
        BotConfig cfg = BotConfig.get();
        if (e == bot || !e.isAlive() || e.isRemoved() || e.level() != bot.level()) return false;
        if (bot.isAlliedTo(e)) return false;
        if (e.isInvisible() && !retaliation) return false;
        if (e instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (p instanceof BotPlayer) return cfg.targetOtherBots || retaliation;
            return switch (cfg.targetPlayers) {
                case ALWAYS -> true;
                case RETALIATE -> retaliation;
                case NEVER -> false;
            };
        }
        if (e instanceof Enemy) {
            // Players leave neutral mobs alone unless provoked
            if (!retaliation && (e.getType() == EntityType.ENDERMAN || e.getType() == EntityType.ZOMBIFIED_PIGLIN)) {
                return false;
            }
            return cfg.targetHostileMobs || retaliation;
        }
        return retaliation; // a wolf, golem, etc. that attacked us
    }

    private boolean stillValid(LivingEntity t) {
        if (!canFight(t, true)) return false;
        if (bot.distanceToSqr(t) > Math.pow(skill.aggroRange * 2.0D, 2)) return false;
        if (!withinLeash(t)) return false;
        return noSightTicks < 100;
    }

    private boolean withinLeash(LivingEntity e) {
        BotConfig cfg = BotConfig.get();
        double max = cfg.roamRadius * cfg.chaseLeash;
        return horizDistSqr(e.position(), bot.home) < max * max;
    }

    private void setTarget(LivingEntity e) {
        target = e;
        reaction = skill.reactionTicks + random.nextInt(4);
        lastTargetPos = e.position();
        targetVel = Vec3.ZERO;
        noSightTicks = 0;
        chargeGoal = rollCharge();
        idleTicks = 0;
    }

    private void clearTarget() {
        target = null;
        critPending = false;
        fleeTicks = 0;
        if (using == Use.BOW || using == Use.SHIELD) stopUsing();
        bot.getInventory().setSelectedSlot(BotClass.SLOT_MELEE);
    }

    private void trackTargetVelocity() {
        Vec3 now = target.position();
        targetVel = targetVel.scale(0.5D).add(now.subtract(lastTargetPos).scale(0.5D));
        lastTargetPos = now;
    }

    // ================================================================== combat

    private void combat(ServerLevel level) {
        LivingEntity t = target;
        double dist = bot.distanceTo(t);
        boolean sight = bot.hasLineOfSight(t);
        noSightTicks = sight ? 0 : noSightTicks + 1;

        // ---- retreat and heal (berserkers never back down)
        if (cls != BotClass.BERSERKER && bot.getHealth() <= 6.0F && fleeTicks == 0 && dist < 6.0D
                && hasFood() && bot.getFoodData().getFoodLevel() < 20) {
            fleeTicks = 30 + random.nextInt(25);
        }
        if (fleeTicks > 0) {
            fleeTicks--;
            flee(level, t, dist);
            return;
        }
        if (using == Use.EAT) {
            if (dist < 4.0D) {
                stopUsing();
            } else {
                lookAtTarget(t, 0.0F);
                forward = -0.5F;
                return;
            }
        }
        if (bot.getHealth() <= skill.eatAtHealth && dist > 7.0D && tryEat(true)) {
            lookAtTarget(t, 0.0F);
            return;
        }

        boolean bow = hasBowAndArrows();
        boolean useBow = bow && (cls.ranged ? dist > 4.5D : dist > 9.0D);
        if (useBow) {
            rangedCombat(level, t, dist, sight);
        } else {
            meleeCombat(level, t, dist, sight);
        }
    }

    private void meleeCombat(ServerLevel level, LivingEntity t, double dist, boolean sight) {
        select(BotClass.SLOT_MELEE);
        lookAtTarget(t, skill.aimJitter);

        if (--strafeTicks <= 0) {
            int base = Math.max(14, 60 - (int) (skill.strafe * 90));
            strafeTicks = base + random.nextInt(base);
            int pick = random.nextInt(5);
            strafeDir = pick <= 1 ? -1 : (pick <= 3 ? 1 : 0);
        }

        double reachDist = eyeToBox(bot.getEyePosition(), t.getBoundingBox());
        float strength = bot.getAttackStrengthScale(0.5F);
        boolean ready = strength >= chargeGoal;

        // ---- shield: up between swings or while walking into arrows
        if (bot.getOffhandItem().is(Items.SHIELD)) {
            boolean incomingRanged = dist > 6.0D && sight && holdsRanged(t);
            boolean threat = (dist < 4.5D && !ready) || incomingRanged;
            if (using == Use.SHIELD) {
                shieldTicks++;
                if (!threat || (ready && reachDist <= skill.reach + 0.3D) || shieldTicks > 60) stopUsing();
            } else if (threat && using == Use.NONE && random.nextDouble() < skill.shieldUse * 0.2D) {
                startShield(level);
            }
        }

        // ---- movement
        if (reachDist > skill.reach) {
            forward = 1.0F;
            sprint = wtapTicks == 0;
            if (sprint && dist > 6.0D && bot.onGround() && random.nextDouble() < 0.06D + skill.strafe * 0.1D) jump = true;
        } else if (dist < 1.6D) {
            forward = -0.5F;
        } else {
            forward = ready ? 1.0F : 0.3F;
            sprint = ready && wtapTicks == 0;
        }
        if (dist < 6.0D) strafe = (float) (strafeDir * skill.strafe);
        if (wtapTicks > 0) {
            forward = Math.min(forward, 0.3F);
            sprint = false;
        }
        avoidHazardsWhileFighting(level);

        // ---- attacking (crits: jump, then hit on the way down)
        if (critPending) {
            sprint = false;
            critTimeout--;
            boolean falling = !bot.onGround() && bot.getDeltaMovement().y < -0.03D;
            if (falling && reachDist <= skill.reach && sight) {
                swingAt(t);
                critPending = false;
            } else if (critTimeout <= 0) {
                critPending = false;
            }
        } else if (ready && reachDist <= skill.reach + 0.6D && sight) {
            boolean canCrit = bot.onGround() && using != Use.SHIELD && !bot.isInWater();
            if (canCrit && random.nextDouble() < skill.critChance * (cls == BotClass.BERSERKER ? 1.5D : 1.0D)) {
                jump = true;
                sprint = false;
                critPending = true;
                critTimeout = 14;
            } else if (reachDist <= skill.reach) {
                swingAt(t);
            }
        }
    }

    private void swingAt(LivingEntity t) {
        if (using == Use.SHIELD) stopUsing(); // can't attack with the shield up
        if (random.nextDouble() < skill.accuracy) {
            bot.attack(t);
        }
        bot.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        bot.resetAttackStrengthTicker();
        bot.resetLastActionTime();
        chargeGoal = rollCharge();
        if (skill.wTap) wtapTicks = 2 + random.nextInt(3);
    }

    private void rangedCombat(ServerLevel level, LivingEntity t, double dist, boolean sight) {
        select(BotClass.SLOT_BOW);

        // ---- keep a comfortable distance and strafe
        if (dist < 8.0D) {
            forward = -1.0F;
        } else if (dist > 16.0D || !sight) {
            forward = 1.0F;
            sprint = using != Use.BOW;
        }
        if (--strafeTicks <= 0) {
            strafeTicks = 20 + random.nextInt(40);
            strafeDir = random.nextBoolean() ? 1 : -1;
        }
        strafe = strafeDir * 0.7F;
        avoidHazardsWhileFighting(level);

        // ---- aim: lead the target by the arrow's flight time and aim above it for the drop
        Vec3 eye = bot.getEyePosition();
        double flight = dist / 2.7D;
        double px = t.getX() + targetVel.x * flight;
        double pz = t.getZ() + targetVel.z * flight;
        double py = t.getY() + t.getBbHeight() * 0.6D;
        double dx = px - eye.x;
        double dz = pz - eye.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float wantYaw = yawTo(dx, dz) + (float) (random.nextGaussian() * skill.bowError);
        float wantPitch = bowPitch(horiz, py - eye.y) + (float) (random.nextGaussian() * skill.bowError * 0.6D);
        turnTo(wantYaw, wantPitch, skill.turnSpeed, 0.0F);

        // ---- draw and release
        if (using != Use.BOW) {
            if (bowCooldown == 0 && sight) {
                ItemStack bowStack = bot.getMainHandItem();
                if (bowStack.is(Items.BOW) && bot.gameMode.useItem(bot, level, bowStack, InteractionHand.MAIN_HAND).consumesAction()) {
                    using = Use.BOW;
                    bowDrawGoal = 20 + random.nextInt(skill == BotSkill.CALM ? 15 : 6);
                }
            }
        } else {
            boolean aimed = Math.abs(Mth.wrapDegrees(wantYaw - yaw)) < 8.0F;
            if (bot.getTicksUsingItem() >= bowDrawGoal && sight && aimed) {
                bot.releaseUsingItem();
                using = Use.NONE;
                bowCooldown = 6 + random.nextInt(10);
            } else if (!sight && bot.getTicksUsingItem() > 60) {
                stopUsing();
            }
        }
    }

    private void flee(ServerLevel level, LivingEntity t, double dist) {
        float away = yawTo(bot.getX() - t.getX(), bot.getZ() - t.getZ());
        if (dangerAhead(level, away)) away += random.nextBoolean() ? 70.0F : -70.0F;
        if (dangerAhead(level, away)) {
            fleeTicks = 0; // cornered, fight instead
            return;
        }
        turnTo(away, 10.0F, 30.0F, 0.0F);
        forward = 1.0F;
        sprint = true;
        if (dist > 5.0D) tryEat(true); // eat on the run once there is a gap
    }

    private void avoidHazardsWhileFighting(ServerLevel level) {
        if (forward > 0.0F && dangerAhead(level, yaw)) forward = 0.0F;
        if (forward < 0.0F && dangerAhead(level, yaw + 180.0F)) forward = 0.0F;
        if (strafe > 0.0F && dangerAhead(level, yaw - 90.0F)) strafe = 0.0F;
        if (strafe < 0.0F && dangerAhead(level, yaw + 90.0F)) strafe = 0.0F;
    }

    private void lookAtTarget(LivingEntity t, float jitter) {
        Vec3 eye = bot.getEyePosition();
        double lead = skill == BotSkill.CALM ? 1.0D : 2.0D;
        double dx = t.getX() + targetVel.x * lead - eye.x;
        double dz = t.getZ() + targetVel.z * lead - eye.z;
        double dy = (t.getY() + t.getBbHeight() * 0.7D) - eye.y;
        turnTo(yawTo(dx, dz), pitchTo(dx, dy, dz), skill.turnSpeed, jitter);
    }

    private float rollCharge() {
        float base = skill.charge + (float) (random.nextGaussian() * 0.04D);
        return Mth.clamp(base, 0.6F, 1.0F);
    }

    private static boolean holdsRanged(LivingEntity t) {
        ItemStack s = t.getMainHandItem();
        return s.is(Items.BOW) || s.is(Items.CROSSBOW) || s.is(Items.TRIDENT);
    }

    // ================================================================== items

    private void select(int slot) {
        Inventory inv = bot.getInventory();
        if (inv.getSelectedSlot() == slot) return;
        if (using == Use.BOW || using == Use.EAT) stopUsing();
        inv.setSelectedSlot(slot);
    }

    private void stopUsing() {
        if (bot.isUsingItem()) bot.stopUsingItem();
        using = Use.NONE;
    }

    private void startShield(ServerLevel level) {
        ItemStack off = bot.getOffhandItem();
        if (bot.gameMode.useItem(bot, level, off, InteractionHand.OFF_HAND).consumesAction()) {
            using = Use.SHIELD;
            shieldTicks = 0;
        }
    }

    private boolean hasBowAndArrows() {
        Inventory inv = bot.getInventory();
        if (!inv.getItem(BotClass.SLOT_BOW).is(Items.BOW)) return false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(Items.ARROW)) return true;
        }
        return false;
    }

    private boolean hasFood() {
        return findFood() >= 0;
    }

    private static boolean isGoodFood(ItemStack s) {
        if (s.isEmpty() || !s.has(DataComponents.FOOD)) return false;
        return !s.is(Items.ROTTEN_FLESH) && !s.is(Items.SPIDER_EYE) && !s.is(Items.POISONOUS_POTATO)
                && !s.is(Items.PUFFERFISH) && !s.is(Items.CHICKEN);
    }

    /** Hotbar slot holding food; pulls food up from the backpack into the food slot if needed. */
    private int findFood() {
        Inventory inv = bot.getInventory();
        if (isGoodFood(inv.getItem(BotClass.SLOT_FOOD))) return BotClass.SLOT_FOOD;
        for (int i = 0; i < 9; i++) if (isGoodFood(inv.getItem(i))) return i;
        if (inv.getItem(BotClass.SLOT_FOOD).isEmpty()) {
            for (int i = 9; i < 36 && i < inv.getContainerSize(); i++) {
                if (isGoodFood(inv.getItem(i))) {
                    inv.setItem(BotClass.SLOT_FOOD, inv.getItem(i));
                    inv.setItem(i, ItemStack.EMPTY);
                    return BotClass.SLOT_FOOD;
                }
            }
        }
        return -1;
    }

    /** Starts or continues eating. Returns true while the bot is busy eating. */
    private boolean tryEat(boolean urgent) {
        if (using == Use.EAT) return true;
        int food = bot.getFoodData().getFoodLevel();
        boolean hurt = bot.getHealth() < bot.getMaxHealth() - 4.0F;
        boolean want = food < 14 || (hurt && food < 18) || (urgent && food < 20);
        if (!want) return false;
        int slot = findFood();
        if (slot < 0) return false;
        select(slot);
        ItemStack stack = bot.getInventory().getItem(slot);
        InteractionResult r = bot.gameMode.useItem(bot, bot.level(), stack, InteractionHand.MAIN_HAND);
        if (r.consumesAction() && bot.isUsingItem()) {
            using = Use.EAT;
            return true;
        }
        select(BotClass.SLOT_MELEE);
        return false;
    }

    // ================================================================== roaming

    private void wander(ServerLevel level) {
        Vec3 pos = bot.position();
        if (bot.getInventory().getSelectedSlot() != BotClass.SLOT_MELEE) select(BotClass.SLOT_MELEE);

        if (idleTicks > 0) {
            idleTicks--;
            glance();
            lastPos = pos;
            return;
        }
        if (waypoint == null || --waypointTicks <= 0 || horizDistSqr(pos, waypoint) < 2.25D) {
            if (waypoint != null && random.nextDouble() < 0.35D) {
                idleTicks = 20 + random.nextInt(70);
                waypoint = null;
                return;
            }
            pickWaypoint(pos, yaw);
        }

        float want = yawTo(waypoint.x - pos.x, waypoint.z - pos.z);
        if (dangerAhead(level, want)) {
            pickWaypoint(pos, want + 180.0F);
            stuckTicks = 0;
            return;
        }
        if (--glanceTicks <= 0) {
            glanceTicks = 30 + random.nextInt(80);
            glancePitch = (float) (random.nextGaussian() * 8.0D);
        }
        turnTo(want, glancePitch, 9.0F, 0.0F);
        forward = Math.abs(Mth.wrapDegrees(want - yaw)) > 60.0F ? 0.2F : 1.0F;
        sprint = wanderSprint;
        if (sprint && bot.onGround() && random.nextDouble() < 0.04D) jump = true; // sprint-jumping like players do

        if (lastPos != null && horizDistSqr(pos, lastPos) < 0.0004D && forward > 0.5F) stuckTicks++;
        else stuckTicks = 0;
        if (stuckTicks == 8) jump = true;
        if (stuckTicks > 30) {
            pickWaypoint(pos, yaw + 90.0F + random.nextInt(180));
            stuckTicks = 0;
        }
        lastPos = pos;
    }

    private void pickWaypoint(Vec3 pos, float heading) {
        BotConfig cfg = BotConfig.get();
        double radius = cfg.roamRadius;
        Vec3 home = bot.home;
        waypointTicks = 200 + random.nextInt(200);
        wanderSprint = random.nextDouble() < (cls == BotClass.SCOUT ? 0.6D : 0.25D);
        if (horizDistSqr(pos, home) > radius * radius) {
            waypoint = home.add(random.nextGaussian() * 6.0D, 0.0D, random.nextGaussian() * 6.0D);
            return;
        }
        for (int i = 0; i < 10; i++) {
            double ang = Math.toRadians(heading + random.nextGaussian() * 70.0D);
            double d = 8.0D + random.nextDouble() * 22.0D;
            Vec3 c = new Vec3(pos.x - Math.sin(ang) * d, pos.y, pos.z + Math.cos(ang) * d);
            if (horizDistSqr(c, home) <= radius * radius) {
                waypoint = c;
                return;
            }
            heading = random.nextFloat() * 360.0F;
        }
        waypoint = home;
    }

    private void glance() {
        if (--glanceTicks <= 0) {
            glanceTicks = 15 + random.nextInt(40);
            glanceYaw = yaw + (float) (random.nextGaussian() * 60.0D);
            glancePitch = (float) (random.nextGaussian() * 15.0D);
        }
        turnTo(glanceYaw, glancePitch, 6.0F, 0.0F);
    }

    // ================================================================== world checks

    /** True when walking one step that way would mean lava, fire, or a drop of more than 3 blocks. */
    private boolean dangerAhead(ServerLevel level, float dirYaw) {
        double rad = Math.toRadians(dirYaw);
        double ax = bot.getX() - Math.sin(rad) * 1.2D;
        double az = bot.getZ() + Math.cos(rad) * 1.2D;
        BlockPos feet = BlockPos.containing(ax, bot.getY() + 0.1D, az);
        if (hazard(level, feet) || hazard(level, feet.above())) return true;
        if (!bot.onGround()) return false;
        for (int i = 0; i <= 3; i++) {
            BlockPos p = feet.below(i);
            if (hazard(level, p)) return true;
            if (level.getFluidState(p).is(FluidTags.WATER)) return false;
            if (solid(level, p)) return false;
        }
        return true;
    }

    private static boolean solid(ServerLevel level, BlockPos p) {
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    private static boolean hazard(ServerLevel level, BlockPos p) {
        if (level.getFluidState(p).is(FluidTags.LAVA)) return true;
        BlockState s = level.getBlockState(p);
        return s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.CACTUS)
                || s.is(Blocks.CAMPFIRE) || s.is(Blocks.SOUL_CAMPFIRE) || s.is(Blocks.POWDER_SNOW)
                || s.is(Blocks.SWEET_BERRY_BUSH);
    }

    // ================================================================== math

    private void turnTo(float wantYaw, float wantPitch, float maxStep, float jitter) {
        float ny = jitter > 0.0F ? wantYaw + (float) (random.nextGaussian() * jitter) : wantYaw;
        float np = jitter > 0.0F ? wantPitch + (float) (random.nextGaussian() * jitter * 0.5D) : wantPitch;
        yaw = stepAngle(yaw, ny, maxStep);
        pitch = stepAngle(pitch, np, Math.max(8.0F, maxStep * 0.8F));
    }

    static float stepAngle(float current, float target, float maxDelta) {
        float diff = Mth.wrapDegrees(target - current);
        if (diff > maxDelta) diff = maxDelta;
        if (diff < -maxDelta) diff = -maxDelta;
        return Mth.wrapDegrees(current + diff);
    }

    private static float yawTo(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private static float pitchTo(double dx, double dy, double dz) {
        return (float) Math.toDegrees(-Math.atan2(dy, Math.max(0.01D, Math.sqrt(dx * dx + dz * dz))));
    }

    /** Low-arc launch angle for a fully drawn bow (speed ~3 blocks/tick, gravity 0.05, a bit of drag). */
    private static float bowPitch(double horiz, double dy) {
        double v = 2.85D;
        double g = 0.05D;
        double v2 = v * v;
        double root = v2 * v2 - g * (g * horiz * horiz + 2.0D * dy * v2);
        if (root < 0.0D) return -45.0F;
        double ang = Math.atan((v2 - Math.sqrt(root)) / (g * Math.max(0.1D, horiz)));
        return (float) -Math.toDegrees(ang);
    }

    private static double horizDistSqr(Vec3 a, Vec3 b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    /** Distance from an eye position to the closest point of a hitbox (vanilla reach rule). */
    static double eyeToBox(Vec3 eye, AABB box) {
        double cx = Mth.clamp(eye.x, box.minX, box.maxX);
        double cy = Mth.clamp(eye.y, box.minY, box.maxY);
        double cz = Mth.clamp(eye.z, box.minZ, box.maxZ);
        double dx = eye.x - cx;
        double dy = eye.y - cy;
        double dz = eye.z - cz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
