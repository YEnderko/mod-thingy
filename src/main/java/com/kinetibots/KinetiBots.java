package com.kinetibots;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** KinetiBots - roaming player bots for Fabric 26.3. Runs on the server; players need nothing installed. */
public final class KinetiBots implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("KinetiBots");

    @Override
    public void onInitialize() {
        BotConfig.load();
        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> BotCommands.register(dispatcher));
        ServerTickEvents.END_SERVER_TICK.register(BotManager::tick);
        ServerLifecycleEvents.SERVER_STARTED.register(BotManager::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(BotManager::onServerStopping);
        LOGGER.info("KinetiBots loaded");
    }
}
