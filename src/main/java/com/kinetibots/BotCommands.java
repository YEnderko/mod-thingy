package com.kinetibots;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * /bots spawn [count] [class] [skill]
 * /bots add <name> [class] [skill]
 * /bots list | info <name> | remove <name> | removeall | sethome <name> | regear <name> | reload
 */
final class BotCommands {

    private static final Random RANDOM = new Random();

    private static final SuggestionProvider<CommandSourceStack> CLASSES = (ctx, b) -> {
        List<String> ids = new ArrayList<>();
        ids.add("random");
        for (BotClass c : BotClass.values()) ids.add(c.id());
        return SharedSuggestionProvider.suggest(ids, b);
    };
    private static final SuggestionProvider<CommandSourceStack> SKILLS = (ctx, b) -> {
        List<String> ids = new ArrayList<>();
        ids.add("random");
        for (BotSkill s : BotSkill.values()) ids.add(s.id());
        return SharedSuggestionProvider.suggest(ids, b);
    };
    private static final SuggestionProvider<CommandSourceStack> BOT_NAMES = (ctx, b) ->
            SharedSuggestionProvider.suggest(BotManager.all().stream().map(p -> p.getGameProfile().name()).toList(), b);

    private BotCommands() {
    }

    static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("bots")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("spawn")
                        .executes(c -> spawn(c, 1, null, null))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 20))
                                .executes(c -> spawn(c, IntegerArgumentType.getInteger(c, "count"), null, null))
                                .then(Commands.argument("class", StringArgumentType.word()).suggests(CLASSES)
                                        .executes(c -> spawn(c, IntegerArgumentType.getInteger(c, "count"), str(c, "class"), null))
                                        .then(Commands.argument("skill", StringArgumentType.word()).suggests(SKILLS)
                                                .executes(c -> spawn(c, IntegerArgumentType.getInteger(c, "count"), str(c, "class"), str(c, "skill")))))))
                .then(Commands.literal("add")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(c -> add(c, str(c, "name"), null, null))
                                .then(Commands.argument("class", StringArgumentType.word()).suggests(CLASSES)
                                        .executes(c -> add(c, str(c, "name"), str(c, "class"), null))
                                        .then(Commands.argument("skill", StringArgumentType.word()).suggests(SKILLS)
                                                .executes(c -> add(c, str(c, "name"), str(c, "class"), str(c, "skill")))))))
                .then(Commands.literal("list").executes(BotCommands::list))
                .then(Commands.literal("info")
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(BOT_NAMES)
                                .executes(c -> info(c, str(c, "name")))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(BOT_NAMES)
                                .executes(c -> remove(c, str(c, "name")))))
                .then(Commands.literal("removeall").executes(c -> {
                    int n = BotManager.removeAll();
                    c.getSource().sendSuccess(() -> Component.literal("Removed " + n + " bots").withStyle(ChatFormatting.YELLOW), true);
                    return n;
                }))
                .then(Commands.literal("sethome")
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(BOT_NAMES)
                                .executes(c -> setHome(c, str(c, "name")))))
                .then(Commands.literal("regear")
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(BOT_NAMES)
                                .executes(c -> regear(c, str(c, "name")))))
                .then(Commands.literal("reload").executes(c -> {
                    BotConfig.load();
                    c.getSource().sendSuccess(() -> Component.literal("KinetiBots config reloaded").withStyle(ChatFormatting.GREEN), true);
                    return 1;
                })));
    }

    private static String str(CommandContext<CommandSourceStack> c, String arg) {
        return StringArgumentType.getString(c, arg);
    }

    /** null = random; returns false (and reports) if the text is not a known class/skill. */
    private static boolean checkChoice(CommandSourceStack src, String raw, Object parsed, String what, Object[] all) {
        if (raw == null || raw.equalsIgnoreCase("random") || parsed != null) return true;
        String options = String.join(", ", Arrays.stream(all).map(o -> o.toString().toLowerCase(Locale.ROOT)).toList());
        src.sendFailure(Component.literal("Unknown " + what + " '" + raw + "'. Options: random, " + options));
        return false;
    }

    private static int spawn(CommandContext<CommandSourceStack> c, int count, String clsRaw, String skillRaw) {
        CommandSourceStack src = c.getSource();
        BotClass cls = BotClass.parse(clsRaw);
        BotSkill skill = BotSkill.parse(skillRaw);
        if (!checkChoice(src, clsRaw, cls, "class", BotClass.values())) return 0;
        if (!checkChoice(src, skillRaw, skill, "skill", BotSkill.values())) return 0;

        MinecraftServer server = src.getServer();
        int room = BotConfig.get().maxBots - BotManager.count();
        if (room <= 0) {
            src.sendFailure(Component.literal("Bot limit reached (maxBots = " + BotConfig.get().maxBots + " in config/kinetibots.json)"));
            return 0;
        }
        count = Math.min(count, room);
        ServerLevel level = src.getLevel();
        Vec3 origin = src.getPosition();
        int made = 0;
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < count; i++) {
            Vec3 pos = count == 1 ? origin : origin.add(RANDOM.nextGaussian() * 1.5D, 0.0D, RANDOM.nextGaussian() * 1.5D);
            try {
                BotPlayer b = BotManager.spawn(server, level, BotManager.randomName(server), pos, RANDOM.nextFloat() * 360.0F, cls, skill, origin);
                if (made > 0) names.append(", ");
                names.append(b.getGameProfile().name()).append(" (").append(b.botClass.label).append('/').append(b.skill.id()).append(')');
                made++;
            } catch (RuntimeException e) {
                src.sendFailure(Component.literal("Could not spawn a bot: " + e.getMessage()));
                KinetiBots.LOGGER.error("Bot spawn failed", e);
                break;
            }
        }
        if (made > 0) {
            String msg = "Spawned " + made + (made == 1 ? " bot: " : " bots: ") + names;
            src.sendSuccess(() -> Component.literal(msg).withStyle(ChatFormatting.GREEN), true);
        }
        return made;
    }

    private static int add(CommandContext<CommandSourceStack> c, String name, String clsRaw, String skillRaw) {
        CommandSourceStack src = c.getSource();
        BotClass cls = BotClass.parse(clsRaw);
        BotSkill skill = BotSkill.parse(skillRaw);
        if (!checkChoice(src, clsRaw, cls, "class", BotClass.values())) return 0;
        if (!checkChoice(src, skillRaw, skill, "skill", BotSkill.values())) return 0;
        if (BotManager.count() >= BotConfig.get().maxBots) {
            src.sendFailure(Component.literal("Bot limit reached (maxBots in config/kinetibots.json)"));
            return 0;
        }
        try {
            Vec3 pos = src.getPosition();
            BotPlayer b = BotManager.spawn(src.getServer(), src.getLevel(), name, pos, src.getRotation().y, cls, skill, pos);
            String msg = "Spawned " + b.getGameProfile().name() + " (" + b.botClass.label + "/" + b.skill.id() + ")";
            src.sendSuccess(() -> Component.literal(msg).withStyle(ChatFormatting.GREEN), true);
            return 1;
        } catch (RuntimeException e) {
            src.sendFailure(Component.literal("Could not spawn " + name + ": " + e.getMessage()));
            return 0;
        }
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        CommandSourceStack src = c.getSource();
        if (BotManager.all().isEmpty()) {
            src.sendSuccess(() -> Component.literal("No bots online. Use /bots spawn [count] [class] [skill]").withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        src.sendSuccess(() -> Component.literal("Bots (" + BotManager.all().size() + "):").withStyle(ChatFormatting.AQUA), false);
        for (BotPlayer b : BotManager.all()) {
            String line = String.format(Locale.ROOT, " %s - %s/%s - %.0f HP - %s", b.getGameProfile().name(),
                    b.botClass.label, b.skill.id(), b.getHealth(), b.brain.status());
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return BotManager.all().size();
    }

    private static BotPlayer find(CommandSourceStack src, String name) {
        BotPlayer b = BotManager.byName(name);
        if (b == null) src.sendFailure(Component.literal("No bot named " + name));
        return b;
    }

    private static int info(CommandContext<CommandSourceStack> c, String name) {
        CommandSourceStack src = c.getSource();
        BotPlayer b = find(src, name);
        if (b == null) return 0;
        List<String> lines = new ArrayList<>();
        lines.add(b.getGameProfile().name() + " - " + b.botClass.label + " / " + b.skill.id());
        lines.add(String.format(Locale.ROOT, "Health %.1f, food %d, at %.0f %.0f %.0f (home %.0f %.0f %.0f)",
                b.getHealth(), b.getFoodData().getFoodLevel(), b.getX(), b.getY(), b.getZ(), b.home.x, b.home.y, b.home.z));
        lines.add("Status: " + b.brain.status());
        StringBuilder gear = new StringBuilder("Gear: ");
        gear.append(itemName(b.getInventory().getItem(BotClass.SLOT_MELEE)));
        ItemStack bow = b.getInventory().getItem(BotClass.SLOT_BOW);
        if (!bow.isEmpty()) gear.append(", ").append(itemName(bow));
        ItemStack off = b.getOffhandItem();
        if (!off.isEmpty()) gear.append(", ").append(itemName(off));
        for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack a = b.getItemBySlot(s);
            if (!a.isEmpty()) gear.append(", ").append(itemName(a));
        }
        lines.add(gear.toString());
        for (String l : lines) src.sendSuccess(() -> Component.literal(l), false);
        return 1;
    }

    private static String itemName(ItemStack s) {
        if (s.isEmpty()) return "nothing";
        return s.getHoverName().getString() + (s.getCount() > 1 ? " x" + s.getCount() : "");
    }

    private static int remove(CommandContext<CommandSourceStack> c, String name) {
        CommandSourceStack src = c.getSource();
        BotPlayer b = find(src, name);
        if (b == null) return 0;
        BotManager.remove(b);
        src.sendSuccess(() -> Component.literal("Removed " + name).withStyle(ChatFormatting.YELLOW), true);
        return 1;
    }

    private static int setHome(CommandContext<CommandSourceStack> c, String name) {
        CommandSourceStack src = c.getSource();
        BotPlayer b = find(src, name);
        if (b == null) return 0;
        b.home = src.getPosition();
        src.sendSuccess(() -> Component.literal(name + " now roams around your position").withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int regear(CommandContext<CommandSourceStack> c, String name) {
        CommandSourceStack src = c.getSource();
        BotPlayer b = find(src, name);
        if (b == null) return 0;
        b.botClass.equip(b, RANDOM);
        src.sendSuccess(() -> Component.literal("Gave " + name + " a new random " + b.botClass.label + " kit").withStyle(ChatFormatting.GREEN), true);
        return 1;
    }
}
