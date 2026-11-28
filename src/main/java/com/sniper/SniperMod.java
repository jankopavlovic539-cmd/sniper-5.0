package com.sniper;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public class SniperMod implements ClientModInitializer {
    public static final SniperBot BOT = new SniperBot();
    public static final ResearchScanner SCANNER = new ResearchScanner();
    public static final OrderBot ORDERS = new OrderBot();
    private static KeyMapping openKey;
    private static KeyMapping toggleKey;

    @Override
    public void onInitializeClient() {
        // Rebindable in Options > Controls > Key Binds > "Sniper"
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("sniper", "main"));
        openKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.sniper.open", InputConstants.KEY_K, cat));

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.sniper.toggle", InputConstants.KEY_J, cat));

        // Typing  //sniper  reaches us as the command "/sniper". We swallow it so it never goes to the server.
        // //sniper            open menu
        // //sniper on|off     start / stop
        // //sniper safe|rage  load a preset
        ClientSendMessageEvents.ALLOW_COMMAND.register(cmd -> {
            try {
            if (!cmd.startsWith("/")) return true;
            String[] a = cmd.substring(1).trim().toLowerCase().split("\\s+");
            if (!a[0].equals("sniper")) return true;
            String sub = a.length > 1 ? a[1] : "";
            switch (sub) {
                case "on" -> BOT.setEnabled(true);
                case "off" -> BOT.setEnabled(false);
                case "safe" -> BOT.loadPreset("SAFE");
                case "rage" -> BOT.loadPreset("RAGE");
                default -> BOT.openRequested = true;
            }
            return false;
            } catch (Throwable t) { Safe.fail("command", t); return true; }
        });

        // Movable profit overlay (position/size/colors are set in the menu's HUD tab)
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath("sniper", "hud"),
                (graphics, tracker) -> {
                    try { SniperHud.draw(graphics, false); }
                    catch (Throwable t) { SniperConfig.INSTANCE.hudEnabled = false; Safe.fail("HUD", t); }
                });

        // lets the order bot answer the server's "enter amount / price" chat prompts
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            try { ORDERS.onChat(message.getString().toLowerCase()); } catch (Throwable t) { Safe.fail("chat listener", t); }
        });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            try {
                while (openKey.consumeClick()) BOT.openRequested = true;
                while (toggleKey.consumeClick()) BOT.setEnabled(!SniperConfig.INSTANCE.enabled);
            } catch (Throwable t) { Safe.fail("keys", t); }
            try { BOT.tick(mc); } catch (Throwable t) { Safe.fail("sniper bot", t); }
            try { SCANNER.tick(mc); } catch (Throwable t) { Safe.fail("research scanner", t); }
            try { ORDERS.tick(mc); } catch (Throwable t) { Safe.fail("order bot", t); }
        });
    }
}
