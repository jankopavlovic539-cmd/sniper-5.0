package com.sniper;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

/** Makes sure a bug inside this mod can never crash the game: errors are logged and the bots switch themselves off. */
final class Safe {
    private Safe() {}

    static void fail(String where, Throwable t) {
        try {
            SniperConfig c = SniperConfig.INSTANCE;
            c.enabled = false;
            c.orderEnabled = false;
            SniperMod.SCANNER.active = false;
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            Files.writeString(FabricLoader.getInstance().getConfigDir().resolve("sniper_debug.log"),
                    "[" + java.time.LocalTime.now().withNano(0) + "] ERROR in " + where + "\n" + sw + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.literal("\u00a7c[Sniper] Error in " + where + " (" + t
                        + ") - the bot stopped. Details: config/sniper_debug.log"), false);
            }
        } catch (Throwable ignored) {}
    }
}
