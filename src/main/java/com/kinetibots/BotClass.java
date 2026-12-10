package com.kinetibots;

import java.util.Locale;
import java.util.Random;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Bot classes. Gear is rolled at random every time a bot spawns, but stays deliberately modest:
 * no diamond or netherite, no enchantments, no golden apples or potions, missing armor pieces are
 * common, and the total armor is capped (see "maxArmorPoints" in the config).
 */
public enum BotClass {
    //           armor chance  leather gold chain copper iron  maxIron  ranged  holdsDistance
    SWORDSMAN("Swordsman", 0.55, new int[]{35, 15, 20, 20, 10}, 1, false),
    ARCHER   ("Archer",    0.45, new int[]{60, 10, 20, 10,  0}, 0, true),
    BERSERKER("Berserker", 0.35, new int[]{40, 20, 20, 15,  5}, 1, false),
    KNIGHT   ("Knight",    0.80, new int[]{ 5, 10, 30, 35, 20}, 2, false),
    SCOUT    ("Scout",     0.30, new int[]{70, 15, 10,  5,  0}, 0, false);

    public final String label;
    final double armorChance;
    final int[] materialWeights;
    final int maxIronPieces;
    /** Prefers to fight from range with a bow. */
    public final boolean ranged;

    BotClass(String label, double armorChance, int[] materialWeights, int maxIronPieces, boolean ranged) {
        this.label = label;
        this.armorChance = armorChance;
        this.materialWeights = materialWeights;
        this.maxIronPieces = maxIronPieces;
        this.ranged = ranged;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static BotClass parse(String raw) {
        if (raw == null) return null;
        String low = raw.toLowerCase(Locale.ROOT);
        for (BotClass c : values()) if (c.id().startsWith(low) || low.startsWith(c.id())) return c;
        if (low.startsWith("bow")) return ARCHER;
        if (low.startsWith("axe")) return BERSERKER;
        if (low.startsWith("tank")) return KNIGHT;
        return null;
    }

    public static BotClass random(Random r) {
        BotConfig.ClassWeights w = BotConfig.get().classWeights;
        return values()[weighted(r, new int[]{w.swordsman, w.archer, w.berserker, w.knight, w.scout})];
    }

    // ------------------------------------------------------------------ hotbar layout

    /** Hotbar slots the AI relies on. */
    public static final int SLOT_MELEE = 0;
    public static final int SLOT_BOW = 1;
    public static final int SLOT_FOOD = 2;
    public static final int SLOT_ARROWS = 9;

    // ------------------------------------------------------------------ gear tables

    // material index: 0 leather, 1 golden, 2 chainmail, 3 copper, 4 iron
    private static final Item[][] ARMOR = {
            {Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS},
            {Items.GOLDEN_HELMET, Items.GOLDEN_CHESTPLATE, Items.GOLDEN_LEGGINGS, Items.GOLDEN_BOOTS},
            {Items.CHAINMAIL_HELMET, Items.CHAINMAIL_CHESTPLATE, Items.CHAINMAIL_LEGGINGS, Items.CHAINMAIL_BOOTS},
            {Items.COPPER_HELMET, Items.COPPER_CHESTPLATE, Items.COPPER_LEGGINGS, Items.COPPER_BOOTS},
            {Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS},
    };
    // vanilla armor points, same layout as above (head, chest, legs, feet)
    private static final int[][] ARMOR_POINTS = {
            {1, 3, 2, 1},
            {2, 5, 3, 1},
            {2, 5, 4, 1},
            {2, 4, 3, 1},
            {2, 6, 5, 2},
    };
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private static final Item[] FOODS = {
            Items.BREAD, Items.BAKED_POTATO, Items.COOKED_BEEF, Items.COOKED_CHICKEN,
            Items.COOKED_PORKCHOP, Items.APPLE, Items.CARROT, Items.COOKED_COD
    };

    /** Clears the bot and gives it a fresh random kit for its class. */
    public void equip(BotPlayer bot, Random r) {
        BotConfig cfg = BotConfig.get();
        Inventory inv = bot.getInventory();
        inv.clearContent();
        for (EquipmentSlot s : ARMOR_SLOTS) bot.setItemSlot(s, ItemStack.EMPTY);
        bot.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);

        // ---- weapons
        switch (this) {
            case SWORDSMAN -> {
                inv.setItem(SLOT_MELEE, new ItemStack(pick(r, cfg,
                        new Item[]{Items.WOODEN_SWORD, Items.STONE_SWORD, Items.COPPER_SWORD, Items.IRON_SWORD},
                        new int[]{25, 40, 20, 15})));
                if (r.nextDouble() < 0.35) bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            }
            case ARCHER -> {
                inv.setItem(SLOT_MELEE, new ItemStack(r.nextBoolean() ? Items.WOODEN_SWORD : Items.STONE_SWORD));
                inv.setItem(SLOT_BOW, new ItemStack(Items.BOW));
                inv.setItem(SLOT_ARROWS, new ItemStack(Items.ARROW, 12 + r.nextInt(21)));
            }
            case BERSERKER -> inv.setItem(SLOT_MELEE, new ItemStack(pick(r, cfg,
                    new Item[]{Items.WOODEN_AXE, Items.STONE_AXE, Items.COPPER_AXE, Items.IRON_AXE},
                    new int[]{15, 45, 25, 15})));
            case KNIGHT -> {
                inv.setItem(SLOT_MELEE, new ItemStack(pick(r, cfg,
                        new Item[]{Items.STONE_SWORD, Items.COPPER_SWORD, Items.IRON_SWORD},
                        new int[]{35, 35, 30})));
                bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            }
            case SCOUT -> {
                inv.setItem(SLOT_MELEE, new ItemStack(pick(r, cfg,
                        new Item[]{Items.WOODEN_SWORD, Items.STONE_SWORD, Items.COPPER_SWORD},
                        new int[]{40, 50, 10})));
                if (r.nextBoolean()) {
                    inv.setItem(SLOT_BOW, new ItemStack(Items.BOW));
                    inv.setItem(SLOT_ARROWS, new ItemStack(Items.ARROW, 6 + r.nextInt(9)));
                }
            }
        }

        // ---- armor: random pieces and materials, then trimmed to the armor cap
        int[] mat = new int[4];
        int ironPieces = 0;
        int maxIron = cfg.allowIronGear ? maxIronPieces : 0;
        for (int i = 0; i < 4; i++) {
            if (r.nextDouble() >= armorChance) {
                mat[i] = -1;
                continue;
            }
            int m = weighted(r, materialWeights);
            if (m == 4 && ironPieces >= maxIron) m = 3; // too much iron -> copper
            if (m == 4) ironPieces++;
            mat[i] = m;
        }
        int points = 0;
        for (int i = 0; i < 4; i++) if (mat[i] >= 0) points += ARMOR_POINTS[mat[i]][i];
        // Over the cap: strip the heaviest pieces down to leather, then remove leather pieces
        while (points > cfg.maxArmorPoints) {
            int worst = -1;
            for (int i = 0; i < 4; i++) {
                if (mat[i] < 0) continue;
                if (worst < 0 || ARMOR_POINTS[mat[i]][i] > ARMOR_POINTS[mat[worst]][worst]) worst = i;
            }
            if (worst < 0) break;
            points -= ARMOR_POINTS[mat[worst]][worst];
            mat[worst] = mat[worst] > 0 ? 0 : -1;
            if (mat[worst] == 0) points += ARMOR_POINTS[0][worst];
        }
        for (int i = 0; i < 4; i++) {
            if (mat[i] >= 0) bot.setItemSlot(ARMOR_SLOTS[i], new ItemStack(ARMOR[mat[i]][i]));
        }

        // ---- food (bots eat to heal, like players; no golden apples)
        inv.setItem(SLOT_FOOD, new ItemStack(FOODS[r.nextInt(FOODS.length)], 3 + r.nextInt(6)));
        inv.setSelectedSlot(SLOT_MELEE);
    }

    private static Item pick(Random r, BotConfig cfg, Item[] items, int[] weights) {
        Item it = items[weighted(r, weights)];
        if (!cfg.allowIronGear) {
            if (it == Items.IRON_SWORD) it = Items.COPPER_SWORD;
            if (it == Items.IRON_AXE) it = Items.COPPER_AXE;
        }
        return it;
    }

    static int weighted(Random r, int[] weights) {
        int total = 0;
        for (int w : weights) total += Math.max(0, w);
        if (total <= 0) return 0;
        int roll = r.nextInt(total);
        for (int i = 0; i < weights.length; i++) {
            roll -= Math.max(0, weights[i]);
            if (roll < 0) return i;
        }
        return weights.length - 1;
    }
}
