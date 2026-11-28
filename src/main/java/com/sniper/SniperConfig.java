package com.sniper;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

import java.nio.file.Files;
import java.nio.file.Path;

public class SniperConfig {
    public String item = "minecraft:netherite_ingot";
    public long buyBelow = 20_000_000L;
    public long sellAbove = 24_000_000L;
    public int checkDelayMs = 1000;
    public int buyDelayMs = 100;
    public int sellDelayMs = 500;
    public boolean enabled = false;
    public String preset = "CUSTOM";   // CUSTOM, SAFE, RAGE
    public int jitterPercent = 0;      // random +/- variation on every delay
    public String ahSearchCommand = "ah {item}";      // {item} = item name
    public String ahSellCommand = "ah sell {price}";  // {price} = your sell price
    public boolean perStack = false;   // false: prices are per item. true: prices are for the whole listing/stack
    public int confirmSlot = -1;       // slot number of the "Yes" button, -1 = auto-detect
    public boolean sellInventory = true; // list any target item found in the inventory
    public boolean appendAmount = true; // add "stack" / the number to the /ah search command
    public int minStack = 1;           // only buy listings with at least this many items
    public int maxBuys = 0;            // 0 = unlimited
    public long minProfit = 0;         // skip deals with less profit than this
    public double taxPercent = 2;      // tax charged on every buy AND every sell
    public int cfgVersion = 0;
    // HUD overlay
    // research watchlist + order bot
    public java.util.List<String> watchlist = new java.util.ArrayList<>(java.util.List.of(
            "minecraft:elytra", "minecraft:respawn_anchor", "minecraft:netherite_ingot", "minecraft:netherite_block",
            "minecraft:ancient_debris", "minecraft:enchanted_golden_apple", "minecraft:dragon_head",
            "minecraft:gilded_blackstone", "minecraft:bone_meal"));
    public boolean autoResearch = false;
    public String lastResearchDay = "";
    public boolean orderEnabled = false;
    public String orderItem = "minecraft:bone_meal";
    public long orderBuyEach = 63, orderSellEach = 630, orderAmount = 100_000_000L;
    public int orderSellThreshold = 64;
    public String ordersCommand = "orders";        // opens the orders menu
    public String orderSellCommand = "sell";       // opens the sell menu
    public boolean hudEnabled = true, hudOnlyRunning = true;
    public boolean hudShowStatus = true, hudShowProfit = true, hudShowPurchases = true, hudShowTimer = true;
    public int hudX = 10, hudY = 10, hudScale = 100, hudOpacity = 75, hudColor = 0;

    /** What a purchase really costs: listing price + tax. */
    public long buyCost(long price) { return Math.round(price * (1 + taxPercent / 100.0)); }
    /** What a sale really pays: sell price - tax. */
    public long sellNet(long price) { return Math.round(price * (1 - taxPercent / 100.0)); }
    public boolean sound = true;
    public boolean chatMessages = true;

    public boolean isRage() { return "RAGE".equals(preset); }

    public static String nextPreset(String p) {
        return switch (p) { case "CUSTOM" -> "SAFE"; case "SAFE" -> "RAGE"; default -> "CUSTOM"; };
    }

    /** SAFE = slow and randomized (looks human). RAGE = near-zero delays. CUSTOM keeps your own numbers. */
    public void applyPreset(String p) {
        preset = p;
        switch (p) {
            case "SAFE" -> { checkDelayMs = 4000; buyDelayMs = 700; sellDelayMs = 2000; jitterPercent = 40; }
            case "RAGE" -> { checkDelayMs = 50; buyDelayMs = 0; sellDelayMs = 0; jitterPercent = 0; }
            default -> { }
        }
    }

    public int jitter(int ms) {
        if (jitterPercent <= 0 || ms <= 0) return ms;
        double f = 1.0 + (Math.random() * 2 - 1) * jitterPercent / 100.0;
        return (int) Math.max(0, Math.round(ms * f));
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("sniper.json");
    public static final SniperConfig INSTANCE = load();

    private static SniperConfig load() {
        try {
            if (Files.exists(FILE)) {
                SniperConfig c = GSON.fromJson(Files.readString(FILE), SniperConfig.class);
                if (c != null) { c.enabled = false; c.orderEnabled = false; if (c.cfgVersion < 2) { c.taxPercent = 2; c.cfgVersion = 2; } return c; } // always start OFF
            }
        } catch (Exception ignored) {}
        SniperConfig n = new SniperConfig();
        n.cfgVersion = 2;
        return n;
    }

    public void save() {
        try { Files.writeString(FILE, GSON.toJson(this)); } catch (Exception ignored) {}
    }

    /** Returns the item, or null if the id is invalid. */
    public static Item resolveItem(String text) {
        if (text == null) return null;
        Identifier id = Identifier.tryParse(text.trim().toLowerCase().replace(' ', '_'));
        if (id == null) return null;
        return BuiltInRegistries.ITEM.getOptional(id).orElse(null);
    }

    public Item targetItem() { return resolveItem(item); }

    /** "20m", "22.5M", "$20,000,000", "500k" -> number. Returns -1 if invalid. */
    public static long parsePrice(String s) {
        if (s == null) return -1;
        s = s.toLowerCase().replace("$", "").replace(",", "").replace("_", "").replace(" ", "");
        if (s.isEmpty()) return -1;
        double mult = 1;
        char last = s.charAt(s.length() - 1);
        switch (last) {
            case 'k' -> mult = 1e3;
            case 'm' -> mult = 1e6;
            case 'b' -> mult = 1e9;
            case 't' -> mult = 1e12;
            default -> {}
        }
        if (mult != 1) s = s.substring(0, s.length() - 1);
        try { return Math.round(Double.parseDouble(s) * mult); }
        catch (NumberFormatException e) { return -1; }
    }

    /** 7520000 -> "7.52M" (for display only). */
    public static String compact(long v) {
        double a = Math.abs((double) v);
        String s;
        if (a >= 1e12) s = trimNum(a / 1e12) + "T";
        else if (a >= 1e9) s = trimNum(a / 1e9) + "B";
        else if (a >= 1e6) s = trimNum(a / 1e6) + "M";
        else if (a >= 1e3) s = trimNum(a / 1e3) + "K";
        else s = String.valueOf((long) a);
        return (v < 0 ? "-" : "") + s;
    }

    private static String trimNum(double d) {
        String s = String.format(java.util.Locale.ROOT, "%.2f", d);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    public static String formatPrice(long v) {
        if (v >= 1_000_000_000L && v % 1_000_000_000L == 0) return (v / 1_000_000_000L) + "B";
        if (v >= 1_000_000L && v % 1_000_000L == 0) return (v / 1_000_000L) + "M";
        if (v >= 1_000L && v % 1_000L == 0) return (v / 1_000L) + "K";
        return Long.toString(v);
    }
}
