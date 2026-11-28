package com.sniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;

/** The small movable overlay that shows the profit of the current run. */
public final class SniperHud {
    public static final int[] COLORS = {0xFF8E3FD0, 0xFF3FA0D0, 0xFF3FD08A, 0xFFD0903F, 0xFFD04F4F};
    private static final int WHITE = 0xFFFFFFFF, GRAY = 0xFF8A8799, GREEN = 0xFF55D68A, RED = 0xFFE05555;

    /** Unscaled size of the box from the last draw (used by the move screen). */
    public static int boxW = 100, boxH = 40;

    private SniperHud() {}

    private static void rrect(GuiGraphics g, int x, int y, int w, int h, int c) {
        g.fill(x + 2, y, x + w - 2, y + h, c);
        g.fill(x, y + 2, x + w, y + h - 2, c);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, c);
    }

    public static int scaledW() { return Math.round(boxW * SniperConfig.INSTANCE.hudScale / 100f); }
    public static int scaledH() { return Math.round(boxH * SniperConfig.INSTANCE.hudScale / 100f); }

    public static void draw(GuiGraphics g, boolean force) {
        SniperConfig c = SniperConfig.INSTANCE;
        SniperBot bot = SniperMod.BOT;
        if (!force && (!c.hudEnabled || (c.hudOnlyRunning && !c.enabled))) return;
        Font f = Minecraft.getInstance().font;

        List<String> labels = new ArrayList<>(), values = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        if (c.hudShowStatus) { labels.add("Status"); values.add(bot.status()); colors.add(c.enabled ? GREEN : RED); }
        if (c.hudShowProfit) {
            long pr = bot.expectedProfit;
            labels.add("Profit");
            values.add((pr > 0 ? "+" : pr < 0 ? "-" : "") + SniperConfig.formatPrice(Math.abs(pr)));
            colors.add(pr > 0 ? GREEN : pr < 0 ? RED : WHITE);
        }
        if (c.hudShowPurchases) {
            labels.add("Bought"); values.add(String.valueOf(bot.bought)); colors.add(WHITE);
            labels.add("Listed"); values.add(String.valueOf(bot.listed)); colors.add(WHITE);
        }
        if (c.hudShowTimer) {
            long s = bot.elapsedMs() / 1000;
            labels.add("Time");
            values.add(String.format("%02d:%02d", s / 60, s % 60));
            colors.add(WHITE);
        }

        int w = Math.max(90, f.width("SNIPER") + 20);
        for (int i = 0; i < labels.size(); i++) w = Math.max(w, f.width(labels.get(i)) + f.width(values.get(i)) + 20);
        int h = 18 + labels.size() * 10 + (labels.isEmpty() ? 0 : 4);
        boxW = w;
        boxH = h;

        int accent = COLORS[c.hudColor % COLORS.length];
        int alpha = Math.max(0, Math.min(255, c.hudOpacity * 255 / 100));
        int bg = (alpha << 24) | 0x12101A;

        var pose = g.pose();
        pose.pushMatrix();
        pose.translate((float) c.hudX, (float) c.hudY);
        pose.scale(c.hudScale / 100f, c.hudScale / 100f);
        rrect(g, 0, 0, w, h, bg);
        g.fill(2, 0, w - 2, 2, accent);
        g.drawString(f, "SNIPER", 6, 5, accent);
        for (int i = 0; i < labels.size(); i++) {
            int y = 16 + i * 10;
            g.drawString(f, labels.get(i), 6, y, GRAY);
            g.drawString(f, values.get(i), w - 6 - f.width(values.get(i)), y, colors.get(i));
        }
        pose.popMatrix();
    }
}
