package com.sniper;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/** Searchable list of every item and block in the game. Click one to pick it. */
public class ItemPickerScreen extends Screen {
    private static final int SIDE = 0xE6171421, CARD_ON = 0xFF2C1A47, ACCENT = 0xFF8E3FD0, ACCENT_DARK = 0xFF5A2A8A;
    private static final int FIELD = 0xFF0E0C14, WHITE = 0xFFFFFFFF, GRAY = 0xFF8A8799;

    private record Entry(String id, String name, String lower, boolean block) {}
    private record Hot(int x, int y, int w, int h, Runnable run) {}

    private static List<Entry> ALL;
    private static boolean blocksOnly = false;

    private final Consumer<String> onPick;
    private final List<Hot> hot = new ArrayList<>();
    private List<Entry> filtered = new ArrayList<>();
    private EditBox search;
    private int page = 0;
    private int X, Y, W, H;

    public ItemPickerScreen(Consumer<String> onPick) {
        super(Component.literal("Pick an item"));
        this.onPick = onPick;
    }

    private static List<Entry> all() {
        if (ALL == null) {
            List<Entry> l = new ArrayList<>();
            for (Item it : BuiltInRegistries.ITEM) {
                if (it == Items.AIR) continue;
                Identifier id = BuiltInRegistries.ITEM.getKey(it);
                String name = new ItemStack(it).getHoverName().getString();
                l.add(new Entry(id.toString(), name, (name + " " + id.getPath().replace('_', ' ')).toLowerCase(), it instanceof BlockItem));
            }
            l.sort(Comparator.comparing(Entry::name));
            ALL = l;
        }
        return ALL;
    }

    private void layout() {
        W = Math.min(width - 16, 420);
        H = Math.min(height - 16, 250);
        X = (width - W) / 2;
        Y = (height - H) / 2;
    }

    @Override
    protected void init() {
        layout();
        search = new EditBox(font, X + 24, Y + 6, W - 140, 12, Component.empty());
        search.setBordered(false);
        search.setMaxLength(40);
        search.setTextColor(WHITE);
        search.setResponder(s -> { page = 0; refilter(); });
        addWidget(search);
        setInitialFocus(search);
        refilter();
    }

    private void refilter() {
        String q = search.getValue().trim().toLowerCase().replace('_', ' ');
        List<Entry> out = new ArrayList<>();
        for (Entry e : all()) {
            if (blocksOnly && !e.block()) continue;
            if (q.isEmpty() || e.lower().contains(q)) out.add(e);
        }
        filtered = out;
    }

    private static void rrect(GuiGraphics g, int x, int y, int w, int h, int c) {
        g.fill(x + 2, y, x + w - 2, y + h, c);
        g.fill(x, y + 2, x + w, y + h - 2, c);
        g.fill(x + 1, y + 1, x + w - 1, y + 1 + h - 2, c);
    }

    private void done(String id) {
        if (id != null) onPick.accept(id);
        minecraft.setScreen(new SniperScreen());
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        layout();
        hot.clear();

        rrect(g, X, Y, W, 22, SIDE);
        g.renderOutline(X + 8, Y + 7, 6, 6, GRAY);
        g.fill(X + 14, Y + 13, X + 16, Y + 15, GRAY);
        if (search.getValue().isEmpty()) g.drawString(font, "Search any item or block...", X + 24, Y + 7, 0xFF55526A);
        String cnt = filtered.size() + " items";
        g.drawString(font, cnt, X + W - 8 - font.width(cnt), Y + 7, GRAY);
        rrect(g, search.getX() - 4, search.getY() - 3, search.getWidth() + 8, search.getHeight() + 6, FIELD);
        search.render(g, mx, my, delta);

        rrect(g, X, Y + 26, W, H - 26, SIDE);
        int y0 = Y + 30, rowH = 14;
        int perPage = Math.max(1, (H - 26 - 28) / rowH);
        int pages = Math.max(1, (filtered.size() + perPage - 1) / perPage);
        page = Math.max(0, Math.min(page, pages - 1));
        for (int k = 0; k < perPage; k++) {
            int idx = page * perPage + k;
            if (idx >= filtered.size()) break;
            Entry e = filtered.get(idx);
            int y = y0 + k * rowH;
            boolean over = mx >= X + 6 && mx < X + W - 6 && my >= y && my < y + rowH;
            if (over) rrect(g, X + 6, y, W - 12, rowH - 1, CARD_ON);
            g.drawString(font, e.name(), X + 12, y + 3, WHITE);
            String id = e.id().replace("minecraft:", "");
            g.drawString(font, id, X + W - 12 - font.width(id), y + 3, GRAY);
            hot.add(new Hot(X + 6, y, W - 12, rowH - 1, () -> done(e.id())));
        }

        int fy = Y + H - 20;
        button(g, X + 8, fy, 20, "<", () -> page = Math.max(0, page - 1));
        String pg = (page + 1) + " / " + pages;
        g.drawString(font, pg, X + 34, fy + 5, GRAY);
        int nx = X + 40 + font.width(pg);
        button(g, nx, fy, 20, ">", () -> page = Math.min(pages - 1, page + 1));
        String bo = blocksOnly ? "Blocks only: ON" : "Blocks only: OFF";
        button(g, X + W - 8 - 70 - 8 - font.width(bo) - 12, fy, font.width(bo) + 12, bo, () -> { blocksOnly = !blocksOnly; page = 0; refilter(); });
        button(g, X + W - 8 - 70, fy, 70, "Cancel", () -> done(null));
    }

    private void button(GuiGraphics g, int x, int y, int w, String label, Runnable r) {
        rrect(g, x, y, w, 16, ACCENT_DARK);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 4, WHITE);
        hot.add(new Hot(x, y, w, 16, r));
    }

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

    @Override
    public void onClose() { minecraft.setScreen(new SniperScreen()); }
}
