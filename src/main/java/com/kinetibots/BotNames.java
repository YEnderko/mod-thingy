package com.kinetibots;

import java.util.Random;
import net.minecraft.server.MinecraftServer;

/** Generates gamer-tag style names (3-16 chars, letters, digits and underscores). */
final class BotNames {

    private static final String[] FIRST = {
            "Swift", "Dark", "Iron", "Frost", "Moss", "Ember", "Silent", "Lucky", "Crimson", "Storm", "Pixel",
            "Rusty", "Shadow", "Quiet", "Wild", "Lone", "Copper", "Ashen", "Sly", "Grim", "Bold", "Sunny",
            "Misty", "Blaze", "Night", "Echo", "Rapid", "Toxic", "Hollow", "Mint", "Neon", "Feral", "Odd"
    };
    private static final String[] SECOND = {
            "Fox", "Wolf", "Raven", "Blade", "Hawk", "Miner", "Pickaxe", "Archer", "Knight", "Viper", "Golem",
            "Badger", "Otter", "Spark", "Rogue", "Ghost", "Lynx", "Crow", "Bear", "Tiger", "Comet", "Moth",
            "Drake", "Rider", "Hunter", "Ninja", "Skull", "Wizard", "Ferret", "Pike", "Tusk", "Squid"
    };

    private BotNames() {
    }

    static boolean valid(String name) {
        return name != null && name.matches("[A-Za-z0-9_]{3,16}");
    }

    static String generate(MinecraftServer server, Random r) {
        String prefix = BotConfig.get().namePrefix.replaceAll("[^A-Za-z0-9_]", "");
        for (int attempt = 0; attempt < 200; attempt++) {
            String core = FIRST[r.nextInt(FIRST.length)] + SECOND[r.nextInt(SECOND.length)];
            switch (r.nextInt(5)) {
                case 0 -> core = core + "_" + r.nextInt(100);
                case 1 -> core = core + (r.nextInt(900) + 100);
                case 2 -> core = "x" + core;
                case 3 -> core = core.toLowerCase();
                default -> { }
            }
            String name = prefix + core;
            if (name.length() > 16) name = name.substring(0, 16);
            if (valid(name) && server.getPlayerList().getPlayerByName(name) == null && !BotManager.isNameTaken(name)) {
                return name;
            }
        }
        return prefix + "Bot" + (1000 + r.nextInt(9000));
    }
}
