package com.sniper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.time.LocalDate;
import java.util.ArrayDeque;

/** Opens /ah for each watched item, records the cheapest and average listing price, then moves on. */
public class ResearchScanner {
    public boolean active;
    public int total, done;
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private boolean waiting;
    private long next, deadline, openedAt = -1;
    private String current;

    public String status() { return "Scanning " + done + "/" + total; }

    public void start() {
        SniperConfig c = SniperConfig.INSTANCE;
        if (c.enabled || c.orderEnabled) {
            SniperMod.BOT.msg("Stop the bot first, then scan.");
            return;
        }
        queue.clear();
        queue.addAll(c.watchlist);
        total = queue.size();
        done = 0;
        active = total > 0;
        waiting = false;
        next = 0;
        c.lastResearchDay = LocalDate.now().toString();
        c.save();
        if (active) SniperMod.BOT.msg("Research scan started (" + total + " items)");
    }

    public void tick(Minecraft mc) {
        SniperConfig c = SniperConfig.INSTANCE;
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) { active = false; return; }
        if (c.enabled || c.orderEnabled) { active = false; return; }
        long now = System.currentTimeMillis();

        if (!active) {
            if (c.autoResearch && !c.watchlist.isEmpty() && mc.screen == null
                    && !LocalDate.now().toString().equals(c.lastResearchDay)) start();
            return;
        }
        if (mc.screen instanceof SniperScreen || mc.screen instanceof ItemPickerScreen || mc.screen instanceof HudEditScreen) return;

        if (!waiting) {
            if (now < next || mc.screen != null) return;
            current = queue.pollFirst();
            if (current == null) {
                active = false;
                SniperMod.BOT.msg("Research scan finished");
                return;
            }
            Item it = SniperConfig.resolveItem(current);
            if (it == null) { done++; return; }
            p.connection.sendCommand(SniperBot.cmd(c.ahSearchCommand, new ItemStack(it).getHoverName().getString(), 0));
            waiting = true;
            openedAt = -1;
            deadline = now + 4000;
        } else if (mc.screen instanceof AbstractContainerScreen<?> cs) {
            if (openedAt < 0) openedAt = now;
            if (now < openedAt + 250) return;
            Item it = SniperConfig.resolveItem(current);
            long low = Long.MAX_VALUE, sum = 0;
            int n = 0;
            if (it != null) {
                for (Slot s : cs.getMenu().slots) {
                    if (s.container instanceof Inventory) continue;
                    ItemStack st = s.getItem();
                    if (st.isEmpty() || !st.is(it)) continue;
                    long u = SniperBot.unitPrice(st, p);
                    if (u <= 0) continue;
                    low = Math.min(low, u);
                    sum += u;
                    n++;
                }
            }
            if (n > 0) SniperHistory.record(current, low, sum / n);
            p.closeContainer();
            waiting = false;
            done++;
            next = now + 1500 + (long) (Math.random() * 1000);
        } else if (now > deadline) {
            waiting = false;
            done++;
            next = now + 1500;
        }
    }
}
