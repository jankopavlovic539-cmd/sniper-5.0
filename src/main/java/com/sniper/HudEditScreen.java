package com.sniper;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Click the overlay to pick it up, move the mouse, click again to drop it. Buttons change size, opacity and color. */
public class HudEditScreen extends Screen {
    private record Hot(int x, int y, int w, int h, Runnable run) {}

    private final List<Hot> hot = new ArrayList<>();
    private boolean grabbed = false;
    private double offX, offY;

    public HudEditScreen() { super(Component.literal("Move HUD")); }

    private void button(GuiGraphics g, int x, int y, int w, String label, Runnable r) {
        g.fill(x + 1, y, x + w - 1, y + 16, 0xFF2C1A47);
        g.fill(x, y + 1, x + w, y + 15, 0xFF2C1A47);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 4, 0xFFFFFFFF);
        hot.add(new Hot(x, y, w, 16, r));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        hot.clear();
        SniperConfig c = SniperConfig.INSTANCE;

        SniperHud.draw(g, true);
        int sw = SniperHud.scaledW(), sh = SniperHud.scaledH();
        if (grabbed) {
            c.hudX = (int) Math.max(0, Math.min(width - sw, mx - offX));
            c.hudY = (int) Math.max(0, Math.min(height - sh, my - offY));
        }
        g.renderOutline(c.hudX - 1, c.hudY - 1, sw + 2, sh + 2, grabbed ? 0xFF55D68A : 0xFF8E3FD0);

        String hint = grabbed ? "Move the mouse, click to drop it" : "Click the box to pick it up";
        g.drawString(font, hint, (width - font.width(hint)) / 2, 12, 0xFFFFFFFF);

        int bw = 78, gap = 4, total = bw * 4 + gap * 3;
        int x0 = (width - total) / 2, y1 = height - 50, y2 = height - 28;
        button(g, x0, y1, bw, "Size -", () -> { c.hudScale = Math.max(50, c.hudScale - 10); });
        button(g, x0 + (bw + gap), y1, bw, "Size " + c.hudScale + "%", () -> {});
        button(g, x0 + 2 * (bw + gap), y1, bw, "Size +", () -> { c.hudScale = Math.min(250, c.hudScale + 10); });
        button(g, x0 + 3 * (bw + gap), y1, bw, "Color", () -> { c.hudColor = (c.hudColor + 1) % SniperHud.COLORS.length; });
        button(g, x0, y2, bw, "Opacity -", () -> { c.hudOpacity = Math.max(10, c.hudOpacity - 10); });
        button(g, x0 + (bw + gap), y2, bw, "Opacity " + c.hudOpacity + "%", () -> {});
        button(g, x0 + 2 * (bw + gap), y2, bw, "Opacity +", () -> { c.hudOpacity = Math.min(100, c.hudOpacity + 10); });
        button(g, x0 + 3 * (bw + gap), y2, bw, "Done", this::onClose);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        for (int i = hot.size() - 1; i >= 0; i--) {
            Hot h = hot.get(i);
            if (mx >= h.x() && mx < h.x() + h.w() && my >= h.y() && my < h.y() + h.h()) {
                h.run().run();
                return true;
            }
        }
        SniperConfig c = SniperConfig.INSTANCE;
        if (grabbed) { grabbed = false; return true; }
        if (mx >= c.hudX && mx < c.hudX + SniperHud.scaledW() && my >= c.hudY && my < c.hudY + SniperHud.scaledH()) {
            grabbed = true;
            offX = mx - c.hudX;
            offY = my - c.hudY;
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void onClose() {
        SniperConfig.INSTANCE.save();
        minecraft.setScreen(new SniperScreen());
    }
}
