package com.sniper;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** ClickGUI-style menu: search bar on top, module list on the left, settings cards on the right. */
public class SniperScreen extends Screen {
    private static final int SIDE = 0xE6171421, CARD = 0xFF1C1829, CARD_ON = 0xFF2C1A47;
    private static final int ACCENT = 0xFF8E3FD0, ACCENT_DARK = 0xFF5A2A8A, FIELD = 0xFF0E0C14;
    private static final int WHITE = 0xFFFFFFFF, GRAY = 0xFF8A8799, RED = 0xFFE05555, GREEN = 0xFF55D68A;
    private static final String[] TABS = {"Trade", "Presets", "Delays", "Commands", "Features", "Research", "Orders", "HUD", "Stats"};
    private static final int ROW = 26;
    private static int tab = 0; // remembered between opens
    private static int researchPage = 0;

    private record Hot(int x, int y, int w, int h, Runnable run) {}

    private final List<Hot> hot = new ArrayList<>();
    private final Map<String, EditBox> fields = new LinkedHashMap<>();
    private int X, Y, W, H, CX, CY, CW;

    public SniperScreen() { super(Component.literal("Sniper")); }

    // ------------------------------------------------------------ layout / widgets

    private void layout() {
        W = Math.min(width - 16, 420);
        H = Math.min(height - 16, 250);
        X = (width - W) / 2;
        Y = (height - H) / 2;
        CX = X + 104;
        CY = Y + 26;
        CW = W - 104;
    }

    private int rowY(int i) { return CY + 5 + i * ROW; }

    private EditBox newBox(int x, int y, int w, String value, int maxLen, String regex) {
        EditBox b = new EditBox(font, x, y, w, 12, Component.empty());
        b.setBordered(false);
        b.setMaxLength(maxLen);
        b.setTextColor(WHITE);
        if (regex != null) b.setFilter(s -> s.matches(regex));
        b.setValue(value);
        addWidget(b);
        return b;
    }

    private void rowField(int row, int w, String key, String value, int maxLen, String regex) {
        int x = CX + CW - 8 - 4 - w;
        fields.put(key, newBox(x, rowY(row) + 7, w, value, maxLen, regex));
    }

    private static final String PRICE_RE = "[0-9.,$kKmMbBtT]*";
    private static final String INT_RE = "[0-9]*";

    @Override
    protected void init() {
        layout();
        fields.clear();
        hot.clear();
        SniperConfig c = SniperConfig.INSTANCE;

        EditBox item = newBox(X + 24, Y + 6, W - 24 - 96 - 58, c.item.replace("minecraft:", ""), 64, null);
        item.setResponder(s -> refreshItem(item));
        refreshItem(item);
        fields.put("item", item);

        switch (tab) {
            case 0 -> {
                rowField(1, 90, "buy", SniperConfig.formatPrice(c.buyBelow), 16, PRICE_RE);
                rowField(2, 90, "sell", SniperConfig.formatPrice(c.sellAbove), 16, PRICE_RE);
                rowField(3, 90, "minStack", String.valueOf(c.minStack), 4, INT_RE);
                rowField(4, 90, "maxBuys", String.valueOf(c.maxBuys), 6, INT_RE);
            }
            case 2 -> {
                rowField(0, 90, "check", String.valueOf(c.checkDelayMs), 6, INT_RE);
                rowField(1, 90, "buyDelay", String.valueOf(c.buyDelayMs), 6, INT_RE);
                rowField(2, 90, "sellDelay", String.valueOf(c.sellDelayMs), 6, INT_RE);
                rowField(3, 90, "jitter", String.valueOf(c.jitterPercent), 3, INT_RE);
            }
            case 3 -> {
                rowField(0, 140, "searchCmd", c.ahSearchCommand, 80, null);
                rowField(1, 140, "sellCmd", c.ahSellCommand, 80, null);
                rowField(2, 140, "ordersCmd", c.ordersCommand, 40, null);
                rowField(3, 140, "orderSellCmd", c.orderSellCommand, 40, null);
            }
            case 4 -> {
                rowField(2, 90, "minProfit", SniperConfig.formatPrice(c.minProfit), 16, PRICE_RE);
                rowField(3, 90, "tax", trimNum(c.taxPercent), 5, "[0-9.]*");
                rowField(6, 90, "confirmSlot", String.valueOf(c.confirmSlot), 4, "-?[0-9]*");
            }
            case 6 -> {
                rowField(2, 90, "oBuy", SniperConfig.formatPrice(c.orderBuyEach), 16, PRICE_RE);
                rowField(3, 90, "oSell", SniperConfig.formatPrice(c.orderSellEach), 16, PRICE_RE);
                rowField(4, 90, "oAmount", SniperConfig.formatPrice(c.orderAmount), 16, PRICE_RE);
                rowField(5, 90, "oThresh", String.valueOf(c.orderSellThreshold), 6, INT_RE);
            }
            default -> {}
        }
    }

    private static String trimNum(double d) {
        return d == Math.floor(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    /** Colors the item box green/red and shows a ghost autocomplete. */
    private void refreshItem(EditBox b) {
        String t = b.getValue().trim().toLowerCase().replace(' ', '_');
        boolean ok = SniperConfig.resolveItem(t) != null;
        b.setTextColor(ok ? GREEN : (t.isEmpty() ? WHITE : RED));
        String sug = null;
        if (!ok && !t.isEmpty() && !t.contains(":")) {
            String best = null;
            for (Identifier id : BuiltInRegistries.ITEM.keySet()) {
                String path = id.getPath();
                if (path.startsWith(t) && (best == null || path.length() < best.length())) best = path;
            }
            if (best != null) sug = best.substring(t.length());
        }
        b.setSuggestion(sug);
    }

    // ------------------------------------------------------------ saving

    private String val(String key) { EditBox e = fields.get(key); return e == null ? null : e.getValue(); }

    private int intVal(String key, int fallback) {
        String v = val(key);
        if (v == null) return fallback;
        try { return Integer.parseInt(v.trim()); } catch (Exception e) { return fallback; }
    }

    private void apply() {
        SniperConfig c = SniperConfig.INSTANCE;
        String it = val("item");
        if (it != null && SniperConfig.resolveItem(it) != null) {
            String v = it.trim().toLowerCase().replace(' ', '_');
            c.item = v.contains(":") ? v : "minecraft:" + v;
        }
        if (val("buy") != null) { long v = SniperConfig.parsePrice(val("buy")); if (v > 0) c.buyBelow = v; }
        if (val("sell") != null) { long v = SniperConfig.parsePrice(val("sell")); if (v > 0) c.sellAbove = v; }
        if (val("minProfit") != null) { long v = SniperConfig.parsePrice(val("minProfit")); if (v >= 0) c.minProfit = v; }
        c.maxBuys = Math.max(0, intVal("maxBuys", c.maxBuys));
        int oldMin = c.minStack;
        c.minStack = Math.max(1, intVal("minStack", c.minStack));
        if (oldMin < 2 && c.minStack >= 2 && !c.perStack) c.perStack = true;   // buying stacks: price per stack
        if (val("confirmSlot") != null) {
            try { c.confirmSlot = Math.max(-1, Integer.parseInt(val("confirmSlot").trim())); } catch (Exception ignored) {}
        }
        if (val("tax") != null) {
            try { c.taxPercent = Math.min(100, Double.parseDouble(val("tax"))); } catch (Exception ignored) {}
        }
        if (val("searchCmd") != null && !val("searchCmd").isBlank()) c.ahSearchCommand = val("searchCmd").trim();
        if (val("sellCmd") != null && !val("sellCmd").isBlank()) c.ahSellCommand = val("sellCmd").trim();

        if (val("ordersCmd") != null && !val("ordersCmd").isBlank()) c.ordersCommand = val("ordersCmd").trim();
        if (val("orderSellCmd") != null && !val("orderSellCmd").isBlank()) c.orderSellCommand = val("orderSellCmd").trim();
        if (val("oBuy") != null) { long v = SniperConfig.parsePrice(val("oBuy")); if (v > 0) c.orderBuyEach = v; }
        if (val("oSell") != null) { long v = SniperConfig.parsePrice(val("oSell")); if (v > 0) c.orderSellEach = v; }
        if (val("oAmount") != null) { long v = SniperConfig.parsePrice(val("oAmount")); if (v > 0) c.orderAmount = v; }
        if (val("oThresh") != null) c.orderSellThreshold = Math.max(1, intVal("oThresh", c.orderSellThreshold));

        int nc = Math.max(50, intVal("check", c.checkDelayMs));
        int nb = Math.max(0, intVal("buyDelay", c.buyDelayMs));
        int ns = Math.max(0, intVal("sellDelay", c.sellDelayMs));
        int nj = Math.min(90, Math.max(0, intVal("jitter", c.jitterPercent)));
        if (nc != c.checkDelayMs || nb != c.buyDelayMs || ns != c.sellDelayMs || nj != c.jitterPercent) c.preset = "CUSTOM";
        c.checkDelayMs = nc; c.buyDelayMs = nb; c.sellDelayMs = ns; c.jitterPercent = nj;
        c.save();
    }

    @Override
    public void onClose() {
        apply();
        super.onClose();
    }

    // ------------------------------------------------------------ drawing helpers

    private static void rrect(GuiGraphics g, int x, int y, int w, int h, int c) {
        g.fill(x + 2, y, x + w - 2, y + h, c);
        g.fill(x, y + 2, x + w, y + h - 2, c);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, c);
    }

    private void txt(GuiGraphics g, String s, int x, int y, int c) { g.drawString(font, s, x, y, c); }

    private void txtR(GuiGraphics g, String s, int xRight, int y, int c) {
        g.drawString(font, s, xRight - font.width(s), y, c);
    }

    private void card(GuiGraphics g, int row, String title, String sub, boolean on) {
        int y = rowY(row);
        rrect(g, CX + 6, y, CW - 12, ROW - 2, on ? CARD_ON : CARD);
        txt(g, title, CX + 14, y + 4, WHITE);
        txt(g, sub, CX + 14, y + 14, GRAY);
    }

    private void toggle(GuiGraphics g, int row, boolean on, Runnable click) {
        int x = CX + CW - 8 - 26, y = rowY(row) + 6;
        rrect(g, x, y, 26, 12, on ? ACCENT : 0xFF3A3548);
        rrect(g, on ? x + 14 : x + 2, y + 2, 10, 8, 0xFFDDDDDD);
        hot.add(new Hot(CX + 6, rowY(row), CW - 12, ROW - 2, click));
    }

    private void value(GuiGraphics g, int row, String s, int color) {
        txtR(g, s, CX + CW - 14, rowY(row) + 9, color);
    }

    // ------------------------------------------------------------ main render

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta); // vanilla blurred background
        layout();
        hot.clear();
        SniperConfig c = SniperConfig.INSTANCE;
        SniperBot bot = SniperMod.BOT;

        // top bar: search / item + status pill
        rrect(g, X, Y, W, 22, SIDE);
        g.renderOutline(X + 8, Y + 7, 6, 6, GRAY);
        g.fill(X + 14, Y + 13, X + 16, Y + 15, GRAY);
        if (val("item") != null && val("item").isEmpty()) txt(g, "Search item to snipe...", X + 24, Y + 7, 0xFF55526A);
        String pill = c.enabled ? "RUNNING" : "STOPPED";
        rrect(g, X + W - 84, Y + 4, 78, 14, c.enabled ? 0xFF2E7D4F : 0xFF7D2E2E);
        txt(g, pill, X + W - 84 + (78 - font.width(pill)) / 2, Y + 7, WHITE);
        hot.add(new Hot(X + W - 84, Y + 4, 78, 14, () -> { apply(); bot.setEnabled(!c.enabled); }));
        rrect(g, X + W - 84 - 58, Y + 4, 52, 14, ACCENT_DARK);
        txt(g, "Browse", X + W - 84 - 58 + (52 - font.width("Browse")) / 2, Y + 7, WHITE);
        hot.add(new Hot(X + W - 84 - 58, Y + 4, 52, 14, () -> {
            apply();
            minecraft.setScreen(new ItemPickerScreen(id -> { c.item = id; c.save(); }));
        }));

        // sidebar
        rrect(g, X, Y + 26, 100, H - 26, SIDE);
        txt(g, "MODULES", X + 10, Y + 32, 0xFF6C6880);
        for (int i = 0; i < TABS.length; i++) {
            int ty = Y + 42 + i * 20;
            boolean sel = i == tab;
            if (sel) {
                rrect(g, X + 6, ty, 88, 17, ACCENT_DARK);
                g.fill(X + 8, ty + 4, X + 10, ty + 14, ACCENT);
            }
            txt(g, TABS[i], X + 16, ty + 5, sel ? WHITE : GRAY);
            final int idx = i;
            hot.add(new Hot(X + 6, ty, 88, 17, () -> { apply(); tab = idx; rebuildWidgets(); }));
        }

        // content panel
        rrect(g, CX, CY, CW, H - 26, SIDE);
        switch (tab) {
            case 0 -> drawTrade(g, c, bot);
            case 1 -> drawPresets(g, c);
            case 2 -> drawDelays(g, c);
            case 3 -> drawCommands(g, c);
            case 4 -> drawFeatures(g, c);
            case 5 -> drawResearch(g, c);
            case 6 -> drawOrders(g, c);
            case 7 -> drawHud(g, c);
            default -> drawStats(g, bot);
        }

        // text fields on top of the panels
        for (EditBox b : fields.values()) {
            rrect(g, b.getX() - 4, b.getY() - 3, b.getWidth() + 8, b.getHeight() + 6, FIELD);
            if (b.isFocused()) g.renderOutline(b.getX() - 4, b.getY() - 3, b.getWidth() + 8, b.getHeight() + 6, ACCENT);
            b.render(g, mx, my, delta);
        }
    }

    // ------------------------------------------------------------ tabs

    private void drawTrade(GuiGraphics g, SniperConfig c, SniperBot bot) {
        card(g, 0, "Bot", c.enabled ? "Running - scanning the AH" : "Stopped", c.enabled);
        toggle(g, 0, c.enabled, () -> { apply(); bot.setEnabled(!c.enabled); });
        card(g, 1, "Buy at or below", c.perStack ? "Price for a stack of " + c.minStack : "Price per item, not per stack", false);
        card(g, 2, "Sell at", c.perStack ? "Lists a stack of " + c.minStack + " for this" : "Price per item to relist for", false);
        card(g, 3, "Min stack size", "1 = any, 64 = full stacks only", false);
        card(g, 4, "Max purchases", "0 = unlimited, then stops", false);
        long net = c.sellNet(c.sellAbove) - c.buyCost(c.buyBelow);
        card(g, 5, c.perStack ? "Profit per stack" : "Profit per item", "After tax on buy and sell", false);
        value(g, 5, (net >= 0 ? "+" : "-") + SniperConfig.compact(Math.abs(net)), net > 0 ? GREEN : RED);
        card(g, 6, "Mode", "Click to change preset", false);
        value(g, 6, c.preset, c.isRage() ? RED : c.preset.equals("SAFE") ? GREEN : WHITE);
        hot.add(new Hot(CX + 6, rowY(6), CW - 12, ROW - 2, () -> { apply(); tab = 1; rebuildWidgets(); }));
        card(g, 7, "Price mode", "Click: price per item / per stack", c.perStack);
        value(g, 7, c.perStack ? "PER STACK" : "PER ITEM", c.perStack ? GREEN : WHITE);
        hot.add(new Hot(CX + 6, rowY(7), CW - 12, ROW - 2, () -> { apply(); c.perStack = !c.perStack; c.save(); }));
    }

    private void presetCard(GuiGraphics g, SniperConfig c, int k, String id, String name, int color, String l1, String l2) {
        int y = CY + 5 + k * (2 * ROW + 2);
        boolean active = c.preset.equals(id);
        rrect(g, CX + 6, y, CW - 12, 2 * ROW - 2, active ? CARD_ON : CARD);
        if (active) g.renderOutline(CX + 6, y, CW - 12, 2 * ROW - 2, ACCENT);
        txt(g, name, CX + 14, y + 5, color);
        if (active) txtR(g, "ACTIVE", CX + CW - 14, y + 5, GREEN);
        txt(g, l1, CX + 14, y + 19, GRAY);
        txt(g, l2, CX + 14, y + 30, GRAY);
        hot.add(new Hot(CX + 6, y, CW - 12, 2 * ROW - 2, () -> SniperMod.BOT.loadPreset(id)));
    }

    private void drawPresets(GuiGraphics g, SniperConfig c) {
        presetCard(g, c, 0, "SAFE", "Safety mode", GREEN,
                "4s checks, slow buy and sell, +-40% random", "timing. Slow, but looks like a human.");
        presetCard(g, c, 1, "CUSTOM", "Custom", WHITE,
                "Use your own numbers from the Delays tab.", "Picking it keeps the current delays.");
        presetCard(g, c, 2, "RAGE", "Rage bot", RED,
                "50ms checks, zero buy/sell delay. Fastest,", "but by far the highest ban risk.");
    }

    private void drawDelays(GuiGraphics g, SniperConfig c) {
        card(g, 0, "Market check", "ms between /ah scans (min 50)", false);
        card(g, 1, "Buy delay", "ms to wait before buying", false);
        card(g, 2, "Sell delay", "ms to wait before listing", false);
        card(g, 3, "Randomize", "+-% variation on every delay", false);
        card(g, 4, "Item wait", "After buying: waits up to 5s for", false);
        txt(g, "the item to land in your inventory,", CX + 14, rowY(4) + 24, GRAY);
        txt(g, "then holds it and runs the sell command.", CX + 14, rowY(4) + 34, GRAY);
    }

    private void drawCommands(GuiGraphics g, SniperConfig c) {
        card(g, 0, "Search cmd", "{item} = item name", false);
        card(g, 1, "Sell cmd", "{price} = sell price", false);
        card(g, 2, "Orders cmd", "Opens the orders menu", false);
        card(g, 3, "Sell menu cmd", "Order bot sells with this", false);
        card(g, 6, "Add amount to /ah", "Adds 'stack' or the number (Min stack)", c.appendAmount);
        toggle(g, 6, c.appendAmount, () -> { c.appendAmount = !c.appendAmount; c.save(); });
        String name = SniperConfig.resolveItem(c.item) == null ? "?" : new ItemStack(SniperConfig.resolveItem(c.item)).getHoverName().getString();
        txt(g, "Sent without the leading slash. Preview:", CX + 14, rowY(4) + 4, GRAY);
        txt(g, "/" + SniperBot.searchCmd(SniperConfig.resolveItem(c.item)), CX + 14, rowY(4) + 16, WHITE);
        txt(g, "/" + SniperBot.cmd(c.ahSellCommand, name, c.sellAbove), CX + 14, rowY(4) + 28, WHITE);
    }

    private void drawFeatures(GuiGraphics g, SniperConfig c) {
        card(g, 0, "Sound on buy", "Ping when something is bought", c.sound);
        toggle(g, 0, c.sound, () -> { c.sound = !c.sound; c.save(); });
        card(g, 1, "Chat messages", "Show [Sniper] updates in chat", c.chatMessages);
        toggle(g, 1, c.chatMessages, () -> { c.chatMessages = !c.chatMessages; c.save(); });
        card(g, 2, "Min profit", "Skip deals below this profit", false);
        card(g, 3, "Tax %", "Charged on every buy and sell", false);
        card(g, 4, "Sell inventory items", "Lists any target item you hold", c.sellInventory);
        toggle(g, 4, c.sellInventory, () -> { c.sellInventory = !c.sellInventory; c.save(); });
        card(g, 5, "Sell now", "Hand + list your item once", false);
        value(g, 5, "Sell >", ACCENT);
        hot.add(new Hot(CX + 6, rowY(5), CW - 12, ROW - 2, () -> { apply(); SniperMod.BOT.sellNow(); }));
        card(g, 6, "Yes-button slot", "-1 = auto-detect the Yes button", false);
        card(g, 7, "Panic key J", "//sniper on | off | safe | rage", false);
    }

    private void drawHud(GuiGraphics g, SniperConfig c) {
        card(g, 0, "Show HUD", "Overlay with your run profit", c.hudEnabled);
        toggle(g, 0, c.hudEnabled, () -> { c.hudEnabled = !c.hudEnabled; c.save(); });
        card(g, 1, "Only while running", "Hide it when the bot is off", c.hudOnlyRunning);
        toggle(g, 1, c.hudOnlyRunning, () -> { c.hudOnlyRunning = !c.hudOnlyRunning; c.save(); });
        card(g, 2, "Show profit", "Estimated profit of this run", c.hudShowProfit);
        toggle(g, 2, c.hudShowProfit, () -> { c.hudShowProfit = !c.hudShowProfit; c.save(); });
        card(g, 3, "Show status", "What the bot is doing", c.hudShowStatus);
        toggle(g, 3, c.hudShowStatus, () -> { c.hudShowStatus = !c.hudShowStatus; c.save(); });
        card(g, 4, "Show purchases", "Bought and listed counts", c.hudShowPurchases);
        toggle(g, 4, c.hudShowPurchases, () -> { c.hudShowPurchases = !c.hudShowPurchases; c.save(); });
        card(g, 5, "Show timer", "How long this run has gone", c.hudShowTimer);
        toggle(g, 5, c.hudShowTimer, () -> { c.hudShowTimer = !c.hudShowTimer; c.save(); });
        card(g, 6, "Accent color", "Click to cycle", false);
        rrect(g, CX + CW - 8 - 26, rowY(6) + 6, 26, 12, SniperHud.COLORS[c.hudColor % SniperHud.COLORS.length]);
        hot.add(new Hot(CX + 6, rowY(6), CW - 12, ROW - 2, () -> { c.hudColor = (c.hudColor + 1) % SniperHud.COLORS.length; c.save(); }));
        card(g, 7, "Move & resize", "Place it anywhere on screen", false);
        value(g, 7, "Open >", ACCENT);
        hot.add(new Hot(CX + 6, rowY(7), CW - 12, ROW - 2, () -> { apply(); minecraft.setScreen(new HudEditScreen()); }));
    }

    private String shortName(String id) {
        Item it = SniperConfig.resolveItem(id);
        String n = it == null ? id : new ItemStack(it).getHoverName().getString();
        return n.length() > 15 ? n.substring(0, 14) + ".." : n;
    }

    private void drawResearch(GuiGraphics g, SniperConfig c) {
        ResearchScanner sc = SniperMod.SCANNER;
        card(g, 0, "Scan prices now", sc.active ? sc.status() : "Checks /ah for every watched item", sc.active);
        value(g, 0, sc.active ? "..." : "Scan >", ACCENT);
        hot.add(new Hot(CX + 6, rowY(0), CW - 12, ROW - 2, () -> { apply(); sc.start(); }));
        card(g, 1, "Auto-scan daily", "Once a day when you are in a world", c.autoResearch);
        toggle(g, 1, c.autoResearch, () -> { c.autoResearch = !c.autoResearch; c.save(); });
        card(g, 2, "Watchlist", "Click a row to snipe it, x removes", false);
        value(g, 2, "+ Add", ACCENT);
        hot.add(new Hot(CX + 6, rowY(2), CW - 12, ROW - 2, () -> {
            apply();
            minecraft.setScreen(new ItemPickerScreen(id -> { if (!c.watchlist.contains(id)) c.watchlist.add(id); c.save(); }));
        }));

        java.time.LocalDate today = java.time.LocalDate.now();
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("MM/dd");
        int hy = rowY(3) + 2;
        int c1 = CX + 118, c2 = CX + 172, c3 = CX + 226;
        txt(g, "Cheapest listing", CX + 14, hy, 0xFF6C6880);
        txt(g, today.minusDays(2).format(fmt), c1, hy, 0xFF6C6880);
        txt(g, today.minusDays(1).format(fmt), c2, hy, 0xFF6C6880);
        txt(g, today.format(fmt), c3, hy, 0xFF6C6880);
        txtR(g, "3d", CX + CW - 26, hy, 0xFF6C6880);

        int y0 = hy + 12;
        int bottom = CY + H - 26 - 14;
        int perPage = Math.max(1, (bottom - y0) / 18);
        int pages = Math.max(1, (c.watchlist.size() + perPage - 1) / perPage);
        researchPage = Math.max(0, Math.min(researchPage, pages - 1));
        for (int k = 0; k < perPage; k++) {
            int idx = researchPage * perPage + k;
            if (idx >= c.watchlist.size()) break;
            String id = c.watchlist.get(idx);
            int y = y0 + k * 18;
            rrect(g, CX + 6, y, CW - 12, 16, CARD);
            hot.add(new Hot(CX + 6, y, CW - 40, 16, () -> { c.item = id; c.save(); rebuildWidgets(); }));
            txt(g, shortName(id), CX + 12, y + 4, WHITE);
            long[] d2 = SniperHistory.day(id, 2), d1 = SniperHistory.day(id, 1), d0 = SniperHistory.day(id, 0);
            txt(g, d2 == null ? "-" : SniperConfig.compact(d2[0]), c1, y + 4, GRAY);
            txt(g, d1 == null ? "-" : SniperConfig.compact(d1[0]), c2, y + 4, GRAY);
            txt(g, d0 == null ? "-" : SniperConfig.compact(d0[0]), c3, y + 4, WHITE);
            long first = d2 != null ? d2[0] : d1 != null ? d1[0] : -1;
            long last = d0 != null ? d0[0] : d1 != null ? d1[0] : -1;
            if (first > 0 && last > 0 && first != last || (first > 0 && last == first)) {
                double pct = (last - first) * 100.0 / first;
                txtR(g, String.format(java.util.Locale.ROOT, "%+.1f%%", pct), CX + CW - 26, y + 4, pct > 0 ? GREEN : pct < 0 ? RED : GRAY);
            }
            txtR(g, "x", CX + CW - 14, y + 4, RED);
            hot.add(new Hot(CX + CW - 24, y, 18, 16, () -> { c.watchlist.remove(id); c.save(); }));
        }
        String pg = "< " + (researchPage + 1) + " / " + pages + " >";
        int px = CX + (CW - font.width(pg)) / 2, py = CY + H - 26 - 12;
        txt(g, pg, px, py, GRAY);
        hot.add(new Hot(px - 4, py - 3, 16, 14, () -> researchPage = Math.max(0, researchPage - 1)));
        hot.add(new Hot(px + font.width(pg) - 12, py - 3, 16, 14, () -> researchPage = Math.min(pages - 1, researchPage + 1)));
    }

    private void drawOrders(GuiGraphics g, SniperConfig c) {
        OrderBot ob = SniperMod.ORDERS;
        card(g, 0, "Order bot", ob.status(), c.orderEnabled);
        toggle(g, 0, c.orderEnabled, () -> {
            apply();
            c.orderEnabled = !c.orderEnabled;
            if (c.orderEnabled) SniperMod.BOT.setEnabled(false);
            ob.reset();
            c.save();
        });
        Item it = SniperConfig.resolveItem(c.orderItem);
        String nm = it == null ? "?" : new ItemStack(it).getHoverName().getString();
        card(g, 1, "Item", "Click to pick any item", false);
        value(g, 1, nm + " >", GREEN);
        hot.add(new Hot(CX + 6, rowY(1), CW - 12, ROW - 2, () -> {
            apply();
            minecraft.setScreen(new ItemPickerScreen(id -> { c.orderItem = id; c.save(); }));
        }));
        card(g, 2, "Order price (each)", "What you pay per item", false);
        card(g, 3, "Sell price (each)", "Price you sell back at", false);
        card(g, 4, "Order size", "Items in the buy order", false);
        card(g, 5, "Sell when holding", "Items before selling", false);
        long per = c.sellNet(c.orderSellEach) - c.buyCost(c.orderBuyEach);
        card(g, 6, "Profit per item", "After tax on buy and sell", false);
        value(g, 6, (per >= 0 ? "+" : "-") + SniperConfig.compact(Math.abs(per)), per > 0 ? GREEN : RED);
        long tot = per * c.orderAmount;
        card(g, 7, "Whole order", "Cash " + SniperConfig.compact(c.buyCost(c.orderBuyEach) * c.orderAmount) + " - click: new order", false);
        value(g, 7, (tot >= 0 ? "+" : "-") + SniperConfig.compact(Math.abs(tot)), tot > 0 ? GREEN : RED);
        hot.add(new Hot(CX + 6, rowY(7), CW - 12, ROW - 2, () -> { ob.forgetOrder(); SniperMod.BOT.msg("Next run will place a new order"); }));
    }

    private void drawStats(GuiGraphics g, SniperBot bot) {
        card(g, 0, "Status", "What the bot is doing now", false);
        value(g, 0, bot.status(), WHITE);
        card(g, 1, "Bought", "Items purchased this session", false);
        value(g, 1, String.valueOf(bot.bought), WHITE);
        card(g, 2, "Spent", "Total paid", false);
        value(g, 2, SniperConfig.formatPrice(bot.spent), WHITE);
        card(g, 3, "Listed", "Items relisted for sale", false);
        value(g, 3, String.valueOf(bot.listed), WHITE);
        card(g, 4, "Expected profit", "If every listing sells", false);
        value(g, 4, (bot.expectedProfit >= 0 ? "+" : "-") + SniperConfig.formatPrice(Math.abs(bot.expectedProfit)),
                bot.expectedProfit >= 0 ? GREEN : RED);
        card(g, 5, "Reset stats", "Click to clear numbers and log", false);
        hot.add(new Hot(CX + 6, rowY(5), CW - 12, ROW - 2, bot::resetStats));
        int ly = rowY(6) + 2;
        for (String line : bot.log()) {
            txt(g, line, CX + 14, ly, GRAY);
            ly += 10;
        }
    }

    // ------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        for (int i = hot.size() - 1; i >= 0; i--) {
            Hot h = hot.get(i);
            if (event.x() >= h.x() && event.x() < h.x() + h.w() && event.y() >= h.y() && event.y() < h.y() + h.h()) {
                h.run().run();
                return true;
            }
        }
        return false;
    }
}
