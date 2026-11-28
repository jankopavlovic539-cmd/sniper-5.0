package com.sniper;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

/**
 * EXPERIMENTAL. Places one big buy order at your low price, then keeps collecting what fills it and sells it.
 * The server's real menus are unknown, so every step is a best guess. Everything it sees is written to
 * config/sniper_debug.log so the guesses can be corrected.
 */
public class OrderBot {
    private enum S { IDLE, WAIT_MENU, PROMPT, COLLECT, SELL }

    private S state = S.IDLE;
    private long next, deadline, openedAt = -1, promptUntil;
    private int lastContainer = -1, clicks, fails, step;
    private boolean placed, acted, ansItem, ansAmount, ansPrice;
    public long soldItems, estProfit;

    public void reset() { state = S.IDLE; next = 0; fails = 0; }
    public void forgetOrder() { placed = false; }

    public String status() {
        if (!SniperConfig.INSTANCE.orderEnabled) return placed ? "Off (order placed)" : "Off";
        return switch (state) {
            case IDLE -> placed ? "Waiting for fills" : "Starting";
            case WAIT_MENU -> "Opening orders menu";
            case PROMPT -> "Creating order";
            case COLLECT -> "Collecting items";
            case SELL -> "Selling";
        };
    }

    private static String clean(String cmd) {
        String s = cmd.trim();
        return s.startsWith("/") ? s.substring(1) : s;
    }

    private static int count(LocalPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < 36; i++) { ItemStack st = p.getInventory().getItem(i); if (st.is(item)) n += st.getCount(); }
        return n;
    }

    private static int findByName(AbstractContainerMenu m, String... names) {
        for (String n : names) {
            for (int i = 0; i < m.slots.size(); i++) {
                Slot s = m.slots.get(i);
                if (s.container instanceof Inventory) continue;
                ItemStack st = s.getItem();
                if (!st.isEmpty() && st.getHoverName().getString().toLowerCase().contains(n)) return i;
            }
        }
        return -1;
    }

    private static int findItemSlot(AbstractContainerMenu m, Item item) {
        for (int i = 0; i < m.slots.size(); i++) {
            Slot s = m.slots.get(i);
            if (!(s.container instanceof Inventory) && s.getItem().is(item)) return i;
        }
        return -1;
    }

    static void dumpQuiet(AbstractContainerScreen<?> cs) {
        StringBuilder sb = new StringBuilder("[" + java.time.LocalTime.now().withNano(0) + "] screen '" + cs.getTitle().getString() + "'");
        int n = 0;
        for (Slot s : cs.getMenu().slots) {
            if (s.container instanceof Inventory) continue;
            ItemStack st = s.getItem();
            if (st.isEmpty()) continue;
            sb.append("\n   slot ").append(s.index).append(": ").append(st.getHoverName().getString())
              .append(" [").append(BuiltInRegistries.ITEM.getKey(st.getItem())).append("]");
            if (++n >= 45) break;
        }
        sb.append("\n");
        try {
            Files.writeString(FabricLoader.getInstance().getConfigDir().resolve("sniper_debug.log"), sb.toString(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {}
    }

    private static void dump(AbstractContainerScreen<?> cs) {
        dumpQuiet(cs);
        SniperMod.BOT.msg("Saw menu '" + cs.getTitle().getString() + "' (details in config/sniper_debug.log)");
    }

    private void fail(long now, String why) {
        fails++;
        SniperMod.BOT.msg("Order bot: " + why);
        state = S.IDLE;
        next = now + 8000;
        if (fails >= 3) {
            SniperConfig.INSTANCE.orderEnabled = false;
            SniperMod.BOT.msg("Order bot stopped after 3 failures - send me config/sniper_debug.log");
        }
    }

    private void finish(long now) {
        state = S.IDLE;
        next = now + SniperConfig.INSTANCE.jitter(15000);
    }

    /** Answers the server's "enter amount / price / item" chat prompts while an order is being created. */
    public void onChat(String m) {
        if (state != S.PROMPT) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        SniperConfig c = SniperConfig.INSTANCE;
        Item item = SniperConfig.resolveItem(c.orderItem);
        if (p == null || item == null) return;
        boolean prompt = m.contains("enter") || m.contains("type") || m.contains("send") || m.contains("how ") || m.contains("?");
        if (!prompt) return;
        if (!ansAmount && (m.contains("amount") || m.contains("quantity") || m.contains("how many"))) {
            ansAmount = true;
            p.connection.sendChat(String.valueOf(c.orderAmount));
        } else if (!ansPrice && m.contains("price")) {
            ansPrice = true;
            p.connection.sendChat(String.valueOf(c.orderBuyEach));
        } else if (!ansItem && (m.contains("item") || m.contains("material") || m.contains("search"))) {
            ansItem = true;
            p.connection.sendChat(new ItemStack(item).getHoverName().getString());
        }
    }

    public void tick(Minecraft mc) {
        SniperConfig c = SniperConfig.INSTANCE;
        LocalPlayer p = mc.player;
        MultiPlayerGameMode gm = mc.gameMode;
        if (p == null || gm == null || !c.orderEnabled || c.enabled) { state = S.IDLE; return; }
        if (mc.screen instanceof SniperScreen || mc.screen instanceof ItemPickerScreen || mc.screen instanceof HudEditScreen) return;
        Item item = SniperConfig.resolveItem(c.orderItem);
        if (item == null) return;
        long now = System.currentTimeMillis();

        switch (state) {
            case IDLE -> {
                if (now < next) return;
                if (mc.screen != null) {
                    if (mc.screen instanceof AbstractContainerScreen<?>) p.closeContainer();
                    return;
                }
                lastContainer = -1;
                openedAt = -1;
                acted = false;
                if (!placed) {
                    ansItem = ansAmount = ansPrice = false;
                    p.connection.sendCommand(clean(c.ordersCommand));
                    state = S.WAIT_MENU;
                    deadline = now + 5000;
                } else if (count(p, item) >= c.orderSellThreshold) {
                    p.connection.sendCommand(clean(c.orderSellCommand));
                    state = S.SELL;
                    step = 0;
                    deadline = now + 3000;
                } else {
                    p.connection.sendCommand(clean(c.ordersCommand));
                    state = S.COLLECT;
                    clicks = 0;
                    deadline = now + 4000;
                }
            }
            case WAIT_MENU -> {
                if (mc.screen instanceof AbstractContainerScreen<?> cs) {
                    if (openedAt < 0) { openedAt = now; return; }
                    if (now < openedAt + 300) return;
                    dump(cs);
                    int slot = findByName(cs.getMenu(), "new order", "create order", "create", "new");
                    if (slot >= 0) {
                        SniperBot.click(gm, p, cs.getMenu().containerId, slot);
                        state = S.PROMPT;
                        promptUntil = now + 25000;
                        lastContainer = cs.getMenu().containerId;
                        acted = true; // the menu we just clicked in is handled
                        SniperMod.BOT.msg("Creating order...");
                    } else {
                        p.closeContainer();
                        fail(now, "couldn't find a 'new order' button");
                    }
                } else if (now > deadline) {
                    fail(now, "orders menu didn't open");
                }
            }
            case PROMPT -> {
                if (now > promptUntil) {
                    if (mc.screen instanceof AbstractContainerScreen<?>) p.closeContainer();
                    if (ansAmount && ansPrice) { placed = true; SniperMod.BOT.msg("Order assumed placed"); finish(now); }
                    else fail(now, "order creation timed out");
                    return;
                }
                if (mc.screen instanceof AbstractContainerScreen<?> cs) {
                    AbstractContainerMenu m = cs.getMenu();
                    if (m.containerId != lastContainer) { lastContainer = m.containerId; openedAt = now; acted = false; return; }
                    if (acted || now < openedAt + 300) return;
                    acted = true;
                    dump(cs);
                    int sel = findItemSlot(m, item);
                    int conf = SniperBot.findConfirm(m);
                    if (sel >= 0 && conf < 0) {
                        SniperBot.click(gm, p, m.containerId, sel);
                    } else if (conf >= 0) {
                        SniperBot.click(gm, p, m.containerId, conf);
                        placed = true;
                        fails = 0;
                        SniperMod.BOT.msg("Order confirmed");
                        p.closeContainer();
                        state = S.IDLE;
                        next = now + 4000;
                    }
                }
            }
            case COLLECT -> {
                if (mc.screen instanceof AbstractContainerScreen<?> cs) {
                    AbstractContainerMenu m = cs.getMenu();
                    if (m.containerId != lastContainer) { lastContainer = m.containerId; openedAt = now; acted = false; return; }
                    if (now < openedAt + 300) return;
                    if (!acted) { dump(cs); acted = true; }
                    int s = findByName(m, "collect all", "collect", "stash", "claim");
                    if (s >= 0 && clicks < 3) {
                        SniperBot.click(gm, p, m.containerId, s);
                        clicks++;
                        openedAt = now;
                    } else {
                        p.closeContainer();
                        finish(now);
                    }
                } else if (now > deadline) {
                    finish(now);
                }
            }
            case SELL -> {
                if (mc.screen instanceof AbstractContainerScreen<?> cs) {
                    AbstractContainerMenu m = cs.getMenu();
                    if (m.containerId != lastContainer) { lastContainer = m.containerId; openedAt = now; step = 0; return; }
                    if (now < openedAt + 300) return;
                    if (step == 0) {
                        dump(cs);
                        int moved = 0;
                        for (int i = 0; i < m.slots.size(); i++) {
                            Slot s = m.slots.get(i);
                            if (!(s.container instanceof Inventory)) continue;
                            ItemStack st = s.getItem();
                            if (st.is(item)) {
                                moved += st.getCount();
                                gm.handleInventoryMouseClick(m.containerId, i, 0, ClickType.QUICK_MOVE, p);
                            }
                        }
                        soldItems += moved;
                        estProfit += moved * (c.sellNet(c.orderSellEach) - c.buyCost(c.orderBuyEach));
                        step = 1;
                        openedAt = now;
                    } else {
                        int conf = findByName(m, "sell", "confirm", "accept");
                        if (conf < 0) conf = SniperBot.findConfirm(m);
                        if (conf >= 0) SniperBot.click(gm, p, m.containerId, conf);
                        p.closeContainer();
                        finish(now);
                    }
                } else if (now > deadline) {
                    finish(now); // the command may have sold directly
                }
            }
        }
    }
}
