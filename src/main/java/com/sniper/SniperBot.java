package com.sniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SniperBot {
    private enum State { IDLE, WAIT_AH, BUYING, WAIT_CONFIRM, SELLING, WAIT_SELL_CONFIRM }

    private long settle() { return SniperConfig.INSTANCE.isRage() ? 40 : 150; }
    private static final Pattern PRICE_LINE = Pattern.compile("(?i)price\\D{0,12}?([0-9][0-9,._]*\\s*[kmbt]?)");
    private static final Pattern DOLLAR = Pattern.compile("\\$\\s*([0-9][0-9,._]*\\s*[kmbt]?)");

    public volatile boolean openRequested = false;

    // ---- stats / log (shown in the Stats tab) ----
    public int bought, listed;
    public long spent, expectedProfit;
    private long lastBuyPrice;
    private int lastCount = 1;
    private final java.util.ArrayDeque<String> log = new java.util.ArrayDeque<>();

    public java.util.List<String> log() { return new java.util.ArrayList<>(log); }
    public long runStart = 0, runEnd = 0;
    public void resetStats() {
        bought = 0; listed = 0; spent = 0; expectedProfit = 0; log.clear();
        runStart = SniperConfig.INSTANCE.enabled ? System.currentTimeMillis() : 0;
        runEnd = 0;
    }
    public long elapsedMs() {
        if (runStart == 0) return 0;
        return (SniperConfig.INSTANCE.enabled ? System.currentTimeMillis() : runEnd) - runStart;
    }

    public String status() {
        if (!SniperConfig.INSTANCE.enabled) return "Stopped";
        return switch (state) {
            case IDLE -> "Idle";
            case WAIT_AH -> "Scanning AH";
            case BUYING -> "Buying";
            case WAIT_CONFIRM -> "Confirming";
            case SELLING -> "Waiting for item";
            case WAIT_SELL_CONFIRM -> "Listing";
        };
    }

    private void onBought() {
        SniperConfig c = SniperConfig.INSTANCE;
        bought++;
        long cost = c.buyCost(lastBuyPrice);   // price + tax
        spent += cost;
        expectedProfit += c.sellNet(sellTotal(lastCount)) - cost;   // sell price - tax
        LocalPlayer pl = Minecraft.getInstance().player;
        if (pl != null && c.sound) pl.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
    }

    private boolean profitOk(long price) {
        SniperConfig c = SniperConfig.INSTANCE;
        long net = c.sellNet(c.sellAbove);
        long cost = c.buyCost(price);
        return net > cost && net - cost >= c.minProfit;
    }

    /** The /ah search command: "ah Obsidian stack" for a full stack, "ah Obsidian 32" for 32, plain "ah Obsidian" for 1. */
    public static String searchCmd(Item item) {
        SniperConfig c = SniperConfig.INSTANCE;
        String name = item == null ? "?" : new ItemStack(item).getHoverName().getString();
        String amt = "";
        if (item != null && c.appendAmount && c.minStack > 1) {
            int max = new ItemStack(item).getMaxStackSize();
            amt = c.minStack >= max ? "stack" : String.valueOf(c.minStack);
        }
        String t = c.ahSearchCommand;
        if (t.contains("{amount}")) t = t.replace("{amount}", amt);
        else if (!amt.isEmpty()) t = t + " " + amt;
        return cmd(t, name, c.sellAbove).replaceAll("\\s+", " ");
    }

    /** Fills {item} / {price} in a command template and strips the leading slash. */
    public static String cmd(String template, String item, long price) {
        String s = template.replace("{item}", item).replace("{price}", String.valueOf(price)).trim();
        return s.startsWith("/") ? s.substring(1) : s;
    }

    private void finishCycle(long now) {
        listed++;
        reset(now);
        if (sellOnly) { sellOnly = false; setEnabled(false); return; }
        SniperConfig c = SniperConfig.INSTANCE;
        if (c.maxBuys > 0 && bought >= c.maxBuys) { setEnabled(false); msg("Max purchases reached - stopped."); }
    }

    private State state = State.IDLE;
    private long nextAt, deadline, openedAt = -1, clickedAt;
    private int targetSlot, targetContainerId;
    private boolean pendingSell = false;
    private long sellDeadline;
    private boolean dumpedConfirm, confirmWarned, sellOnly;
    private int lastSoldCount = -1, failedSells;
    private String clickTitle = "";

    public void setEnabled(boolean on) {
        boolean was = SniperConfig.INSTANCE.enabled;
        if (on) SniperConfig.INSTANCE.orderEnabled = false;
        SniperConfig.INSTANCE.enabled = on;
        if (on && !was) {               // a new run starts: profit counter and timer restart
            bought = 0; listed = 0; spent = 0; expectedProfit = 0;
            runStart = System.currentTimeMillis(); runEnd = 0;
        } else if (!on && was) {
            runEnd = System.currentTimeMillis();
        }
        state = State.IDLE;
        nextAt = 0;
        pendingSell = false;
        Minecraft mc = Minecraft.getInstance();
        if (!on && mc.player != null && mc.screen instanceof AbstractContainerScreen<?>) mc.player.closeContainer();
        msg(on ? "Bot ON" : "Bot OFF");
    }

    /** Puts the target item from the inventory into the hand and lists it with the sell command, once. */
    public void sellNow() {
        SniperConfig c = SniperConfig.INSTANCE;
        if (c.targetItem() == null) return;
        if (c.enabled) { pendingSell = true; msg("Will list the item in your inventory on the next cycle"); return; }
        c.enabled = true;
        c.orderEnabled = false;
        if (runStart == 0) { runStart = System.currentTimeMillis(); runEnd = 0; }
        sellOnly = true;
        pendingSell = true;
        failedSells = 0;
        lastSoldCount = -1;
        state = State.SELLING;
        sellDeadline = System.currentTimeMillis() + 2000;
        nextAt = 0;
    }

    public void loadPreset(String p) {
        SniperConfig c = SniperConfig.INSTANCE;
        c.applyPreset(p);
        c.save();
        msg("Preset: " + p + (c.isRage() ? " (very aggressive, high ban risk)" : ""));
    }

    public void msg(String s) {
        log.addFirst(s);
        while (log.size() > 6) log.removeLast();
        if (!SniperConfig.INSTANCE.chatMessages) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(Component.literal("\u00a7b[Sniper]\u00a7r " + s), false);
    }

    private void reset(long now) {
        state = State.IDLE;
        openedAt = -1;
        nextAt = now + SniperConfig.INSTANCE.jitter(SniperConfig.INSTANCE.checkDelayMs);
    }

    public void tick(Minecraft mc) {
        if (openRequested && mc.screen == null && mc.player != null) {
            openRequested = false;
            mc.setScreen(new SniperScreen());
            return;
        }
        LocalPlayer p = mc.player;
        MultiPlayerGameMode gm = mc.gameMode;
        SniperConfig cfg = SniperConfig.INSTANCE;
        if (p == null || gm == null) { state = State.IDLE; return; }
        if (!cfg.enabled || mc.screen instanceof SniperScreen) return;

        Item target = cfg.targetItem();
        if (target == null) return;
        long now = System.currentTimeMillis();

        switch (state) {
            case IDLE -> {
                if (now < nextAt) return;
                if (mc.screen != null) {
                    if (mc.screen instanceof AbstractContainerScreen<?>) p.closeContainer();
                    return;
                }
                int have = totalCount(p, target);
                if (have > 0 && (pendingSell || cfg.sellInventory)) {
                    if (lastSoldCount >= 0 && have >= lastSoldCount) failedSells++; else failedSells = 0;
                    lastSoldCount = -1;
                    if (failedSells >= 3) {
                        failedSells = 0;
                        pendingSell = false;
                        cfg.sellInventory = false;
                        cfg.save();
                        msg("Selling keeps failing - turned off 'Sell inventory items'. Check the sell command (Commands tab).");
                    } else {
                        state = State.SELLING;
                        sellDeadline = now + 5000;
                        nextAt = now + cfg.jitter(cfg.sellDelayMs);
                        return;
                    }
                }
                lastSoldCount = -1;
                pendingSell = false;
                String name = new ItemStack(target).getHoverName().getString();
                p.connection.sendCommand(searchCmd(target));
                state = State.WAIT_AH;
                openedAt = -1;
                deadline = now + 4000;
            }
            case WAIT_AH -> {
                if (mc.screen instanceof AbstractContainerScreen<?> cs) {
                    if (openedAt < 0) openedAt = now;
                    if (now < openedAt + settle()) return;
                    AbstractContainerMenu menu = cs.getMenu();
                    int best = -1;
                    long bestPrice = Long.MAX_VALUE;
                    for (int i = 0; i < menu.slots.size(); i++) {
                        Slot s = menu.slots.get(i);
                        if (s.container instanceof Inventory) continue;
                        ItemStack st = s.getItem();
                        if (st.isEmpty() || !st.is(target) || st.getCount() < cfg.minStack) continue;
                        long price = listingPrice(st, p);
                        if (price > 0 && price < bestPrice) { bestPrice = price; best = i; }
                    }
                    if (best >= 0 && bestPrice <= cfg.buyBelow && profitOk(bestPrice)) {
                        targetSlot = best;
                        targetContainerId = menu.containerId;
                        state = State.BUYING;
                        nextAt = now + cfg.jitter(cfg.buyDelayMs);
                        msg("Deal found: " + SniperConfig.formatPrice(bestPrice));
                    } else {
                        p.closeContainer();
                        reset(now);
                    }
                } else if (now > deadline) {
                    reset(now);
                }
            }
            case BUYING -> {
                if (now < nextAt) return;
                if (!(mc.screen instanceof AbstractContainerScreen<?> cs) || cs.getMenu().containerId != targetContainerId) {
                    reset(now);
                    return;
                }
                ItemStack st = cs.getMenu().slots.get(targetSlot).getItem();
                if (!st.is(target) || st.getCount() < cfg.minStack || listingPrice(st, p) > cfg.buyBelow || listingPrice(st, p) <= 0) {
                    p.closeContainer();
                    reset(now);
                    return;
                }
                lastBuyPrice = priceOf(st, p);
                lastCount = st.getCount();
                clickTitle = cs.getTitle().getString();
                confirmWarned = false;
                click(gm, p, targetContainerId, targetSlot);
                clickedAt = now;
                openedAt = -1;
                deadline = now + 5000;
                state = State.WAIT_CONFIRM;
            }
            case WAIT_CONFIRM -> {
                if (mc.screen instanceof AbstractContainerScreen<?> cs) {
                    AbstractContainerMenu m = cs.getMenu();
                    String title = cs.getTitle().getString();
                    boolean isNew = m.containerId != targetContainerId || !title.equals(clickTitle);
                    if (isNew) {   // the "do you want to buy this?" pop-up
                        if (openedAt < 0) openedAt = now;
                        if (now < openedAt + settle()) return;
                        if (!dumpedConfirm) { dumpedConfirm = true; OrderBot.dumpQuiet(cs); }
                        long shown = shownPrice(m, p);
                        if (shown > 0 && normPrice(shown, lastCount) > cfg.buyBelow) {
                            p.closeContainer();   // price on the pop-up is too high: don't click yes
                            msg("Price on the confirm screen was too high - cancelled");
                            reset(now);
                            return;
                        }
                        int c = (cfg.confirmSlot >= 0 && cfg.confirmSlot < m.slots.size()) ? cfg.confirmSlot : findConfirm(m);
                        if (c >= 0) {
                            msg("Pop-up '" + title + "': clicking Yes (slot " + c + ")");
                            click(gm, p, m.containerId, c);
                            pendingSell = true; onBought();
                            msg("Bought. Preparing to sell...");
                            state = State.SELLING;
                            sellDeadline = now + 5000;
                            nextAt = now + Math.max(cfg.jitter(cfg.sellDelayMs), cfg.isRage() ? 0 : 400);
                            return;
                        }
                        if (!confirmWarned) {
                            confirmWarned = true;
                            OrderBot.dumpQuiet(cs);
                            msg("No Yes button found on '" + title + "' - see config/sniper_debug.log");
                        }
                    }
                } else if (mc.screen != null) {   // dialog pop-up: "Are you sure you want to buy this?" with No / Yes buttons
                    Screen sc = mc.screen;
                    if (openedAt < 0) openedAt = now;
                    if (now < openedAt + settle() + 100) return;
                    AbstractWidget yes = DialogHelper.findButton(sc, true);
                    if (yes != null) {
                        long shown = DialogHelper.shownPrice(sc);
                        if (shown > 0 && normPrice(shown, lastCount) > cfg.buyBelow) {
                            AbstractWidget no = DialogHelper.findButton(sc, false);
                            if (no != null) DialogHelper.click(sc, no); else mc.setScreen(null);
                            msg("Price on the pop-up was too high - clicked No");
                            reset(now);
                            return;
                        }
                        msg("Pop-up '" + sc.getTitle().getString() + "': clicking Yes");
                        DialogHelper.click(sc, yes);
                        pendingSell = true; onBought();
                        msg("Bought. Preparing to sell...");
                        state = State.SELLING;
                        sellDeadline = now + 5000;
                        nextAt = now + Math.max(cfg.jitter(cfg.sellDelayMs), cfg.isRage() ? 0 : 400);
                        return;
                    }
                    if (!confirmWarned) {
                        confirmWarned = true;
                        DialogHelper.dumpToLog(sc);
                        msg("A pop-up opened but I found no Yes button - see config/sniper_debug.log");
                    }
                } else if (now > clickedAt + 400) {
                    pendingSell = true; onBought(); // server bought without a confirm screen
                    state = State.SELLING;
                    sellDeadline = now + 5000;
                    nextAt = now + cfg.jitter(cfg.sellDelayMs);
                    return;
                }
                if (now > deadline) {
                    if (mc.screen instanceof AbstractContainerScreen<?> cs2) {
                        OrderBot.dumpQuiet(cs2);
                        msg("Confirm step timed out on '" + cs2.getTitle().getString() + "' - see config/sniper_debug.log");
                    }
                    if (mc.screen != null && !(mc.screen instanceof AbstractContainerScreen<?>)) mc.setScreen(null);
                    p.closeContainer();
                    reset(now);
                }
            }
            case SELLING -> {
                if (now < nextAt) return;
                if (mc.screen != null) {
                    if (mc.screen instanceof AbstractContainerScreen<?>) p.closeContainer();
                    else if (now > nextAt + 8000) mc.setScreen(null);   // a leftover pop-up is blocking us
                    return;
                }
                int i = findSellSlot(p, target);
                if (i < 0) {
                    if (now < sellDeadline) { nextAt = now + 50; return; } // item may still be arriving
                    pendingSell = false;
                    if (sellOnly) { sellOnly = false; setEnabled(false); msg("Nothing to sell - that item isn't in your inventory"); return; }
                    reset(now);
                    return;
                }
                if (i >= 9) { // move into hotbar slot 1
                    msg("Step 1/3: moving the bought item to your hotbar");
                    gm.handleInventoryMouseClick(p.inventoryMenu.containerId, i, 0, ClickType.SWAP, p);
                    nextAt = now + (cfg.isRage() ? 30 : 150);
                    return;
                }
                if (p.getInventory().getSelectedSlot() != i) {
                    msg("Step 2/3: holding the item in your main hand (hotbar slot " + (i + 1) + ")");
                    p.getInventory().setSelectedSlot(i);
                    nextAt = now + (cfg.isRage() ? 30 : 100); // let the server learn the selected slot first
                    return;
                }
                lastSoldCount = totalCount(p, target);
                int held = p.getInventory().getItem(i).getCount();
                long listPrice = sellTotal(held);   // total price for exactly the items in your hand
                p.connection.sendCommand(cmd(cfg.ahSellCommand, new ItemStack(target).getHoverName().getString(), listPrice));
                msg("Step 3/3: listing " + held + " item(s) for " + SniperConfig.compact(listPrice) + " in total");
                pendingSell = false;
                clickedAt = now;
                openedAt = -1;
                deadline = now + 2500;
                state = State.WAIT_SELL_CONFIRM;
            }
            case WAIT_SELL_CONFIRM -> {
                if (mc.screen instanceof AbstractContainerScreen<?> cs) {
                    if (openedAt < 0) openedAt = now;
                    if (now < openedAt + settle()) return;
                    int c = findConfirm(cs.getMenu());
                    if (c >= 0) {
                        click(gm, p, cs.getMenu().containerId, c);
                        p.closeContainer();
                        finishCycle(now);
                        return;
                    }
                } else if (mc.screen != null) {   // dialog pop-up for listing the item
                    if (openedAt < 0) openedAt = now;
                    if (now >= openedAt + settle() + 100) {
                        AbstractWidget yes2 = DialogHelper.findButton(mc.screen, true);
                        if (yes2 != null) {
                            DialogHelper.click(mc.screen, yes2);
                            finishCycle(now);
                            return;
                        }
                    }
                } else if (now > clickedAt + 1200) {
                    finishCycle(now);
                    return;
                }
                if (now > deadline) { p.closeContainer(); reset(now); }
            }
        }
    }

    // ---- helpers ----

    /** The single place that sends a slot click. If a Minecraft update renames this API, fix it here. */
    static void click(MultiPlayerGameMode gm, LocalPlayer p, int containerId, int slot) {
        gm.handleInventoryMouseClick(containerId, slot, 0, ClickType.PICKUP, p);
    }

    private static int totalCount(LocalPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < 36; i++) { ItemStack st = p.getInventory().getItem(i); if (st.is(item)) n += st.getCount(); }
        return n;
    }

    private static int findItem(LocalPlayer p, Item item) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) if (inv.getItem(i).is(item)) return i;
        return -1;
    }

    private static final Pattern POSITIVE = Pattern.compile("\\b(yes|confirm|accept|purchase|buy|ok)\\b");
    private static final Pattern NEGATIVE = Pattern.compile("\\b(no|cancel|deny|decline|back|close)\\b");

    private static boolean isGreen(ItemStack st) {
        return st.is(Items.LIME_STAINED_GLASS_PANE) || st.is(Items.LIME_STAINED_GLASS) || st.is(Items.LIME_CONCRETE)
                || st.is(Items.LIME_WOOL) || st.is(Items.GREEN_STAINED_GLASS_PANE) || st.is(Items.GREEN_STAINED_GLASS)
                || st.is(Items.GREEN_CONCRETE) || st.is(Items.GREEN_WOOL) || st.is(Items.EMERALD_BLOCK);
    }

    /** Finds the "Yes" / "Confirm" button on a confirm screen: by name first, then by green color. Never picks No/Cancel. */
    static int findConfirm(AbstractContainerMenu menu) {
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (s.container instanceof Inventory) continue;
            ItemStack st = s.getItem();
            if (st.isEmpty()) continue;
            String n = st.getHoverName().getString().toLowerCase();
            if (NEGATIVE.matcher(n).find()) continue;
            if (POSITIVE.matcher(n).find()) return i;
        }
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (s.container instanceof Inventory) continue;
            ItemStack st = s.getItem();
            if (st.isEmpty() || !isGreen(st)) continue;
            if (NEGATIVE.matcher(st.getHoverName().getString().toLowerCase()).find()) continue;
            return i;
        }
        return -1;
    }

    /** Total price shown on a confirm screen (from item lore), or -1. */
    static long shownPrice(AbstractContainerMenu m, LocalPlayer p) {
        for (Slot s : m.slots) {
            if (s.container instanceof Inventory) continue;
            ItemStack st = s.getItem();
            if (st.isEmpty()) continue;
            long v = priceOf(st, p);
            if (v > 0) return v;
        }
        return -1;
    }

    /** A total price for `count` items, expressed in the units of your limits (per item, or per stack of Min stack size). */
    static long normPrice(long total, int count) {
        SniperConfig c = SniperConfig.INSTANCE;
        long n = Math.max(1, count);
        return c.perStack ? total * Math.max(1, c.minStack) / n : total / n;
    }

    /** The total /ah sell price for `count` items. Per-stack mode: your "Sell at" is the price of a stack of Min stack size. */
    static long sellTotal(int count) {
        SniperConfig c = SniperConfig.INSTANCE;
        int n = Math.max(1, count);
        if (c.perStack) return Math.max(1, Math.round(c.sellAbove * (double) n / Math.max(1, c.minStack)));
        return c.sellAbove * n;
    }

    /** Prefers the stack that was just bought (same size), otherwise any stack of the item. */
    private int findSellSlot(LocalPlayer p, Item item) {
        if (lastCount > 0) {
            for (int i = 0; i < 36; i++) {
                ItemStack st = p.getInventory().getItem(i);
                if (st.is(item) && st.getCount() == lastCount) return i;
            }
        }
        return findItem(p, item);
    }

    /** The price the bot compares with your limit: whole listing in per-stack mode, one item otherwise. */
    static long listingPrice(ItemStack st, LocalPlayer p) {
        SniperConfig c = SniperConfig.INSTANCE;
        if (!c.perStack) return unitPrice(st, p);
        long t = priceOf(st, p);
        return t <= 0 ? -1 : t * Math.max(1, c.minStack) / Math.max(1, st.getCount());   // price of one "stack"
    }

    /** Price of ONE item in a listing (listing price divided by stack size). -1 if unknown. */
    static long unitPrice(ItemStack st, LocalPlayer p) {
        long t = priceOf(st, p);
        return t <= 0 ? -1 : t / Math.max(1, st.getCount());
    }

    /** Reads the listing price from the item's tooltip. Returns -1 if none found. */
    static long priceOf(ItemStack st, LocalPlayer p) {
        List<Component> lines = st.getTooltipLines(Item.TooltipContext.EMPTY, p, TooltipFlag.NORMAL);
        for (Component line : lines) {
            Matcher m = PRICE_LINE.matcher(line.getString());
            if (m.find()) { long v = SniperConfig.parsePrice(m.group(1)); if (v > 0) return v; }
        }
        for (Component line : lines) {
            Matcher m = DOLLAR.matcher(line.getString());
            if (m.find()) { long v = SniperConfig.parsePrice(m.group(1)); if (v > 0) return v; }
        }
        return -1;
    }
}
