package com.sniper;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The server's "Are you sure you want to buy this?  [No] [Yes]" pop-up is a normal Minecraft dialog screen,
 * not a chest menu. This finds its Yes/No buttons and clicks them.
 */
public final class DialogHelper {
    private static final Pattern YES = Pattern.compile("^\\W*(yes|confirm|accept|buy|ok)\\b");
    private static final Pattern NO = Pattern.compile("^\\W*(no|cancel|deny|decline|back)\\b");
    private static final Pattern DOLLAR = Pattern.compile("\\$\\s*([0-9][0-9,._]*\\s*[kmbt]?)", Pattern.CASE_INSENSITIVE);

    private DialogHelper() {}

    private static void collect(List<? extends GuiEventListener> in, List<AbstractWidget> out) {
        for (GuiEventListener l : in) {
            if (l instanceof AbstractWidget w) out.add(w);
            if (l instanceof ContainerEventHandler ceh) collect(ceh.children(), out);
        }
    }

    public static List<AbstractWidget> widgets(Screen s) {
        List<AbstractWidget> out = new ArrayList<>();
        collect(s.children(), out);
        return out;
    }

    private static String text(AbstractWidget w) {
        return w.getMessage() == null ? "" : w.getMessage().getString().trim().toLowerCase();
    }

    /** The Yes button (only if a No button exists too), or the No button. Null if not found. */
    public static AbstractWidget findButton(Screen s, boolean yes) {
        AbstractWidget yesBtn = null, noBtn = null;
        for (AbstractWidget w : widgets(s)) {
            if (!(w instanceof AbstractButton) || !w.visible) continue;
            String t = text(w);
            if (t.isEmpty() || t.length() > 24) continue;
            if (NO.matcher(t).find()) noBtn = w;
            else if (YES.matcher(t).find()) yesBtn = w;
        }
        if (yes) return (yesBtn != null && noBtn != null) ? yesBtn : null;
        return noBtn;
    }

    /** The price written on the pop-up (e.g. "$928K"), or -1 if none was found. */
    public static long shownPrice(Screen s) {
        for (AbstractWidget w : widgets(s)) {
            if (w instanceof AbstractButton) continue;
            Matcher m = DOLLAR.matcher(w.getMessage() == null ? "" : w.getMessage().getString());
            if (m.find()) {
                long v = SniperConfig.parsePrice(m.group(1));
                if (v > 0) return v;
            }
        }
        return -1;
    }

    /** Clicks the middle of a button like a real left click. */
    public static void click(Screen s, AbstractWidget w) {
        double cx = w.getX() + w.getWidth() / 2.0;
        double cy = w.getY() + w.getHeight() / 2.0;
        s.mouseClicked(new MouseButtonEvent(cx, cy, new MouseButtonInfo(0, 0)), false);
    }

    public static void dumpToLog(Screen s) {
        StringBuilder sb = new StringBuilder("[" + java.time.LocalTime.now().withNano(0) + "] dialog '" + s.getTitle().getString() + "'");
        for (AbstractWidget w : widgets(s)) {
            sb.append("\n   ").append(w.getClass().getSimpleName()).append(" '").append(text(w)).append("' at ")
              .append(w.getX()).append(",").append(w.getY());
        }
        sb.append("\n");
        try {
            Files.writeString(FabricLoader.getInstance().getConfigDir().resolve("sniper_debug.log"), sb.toString(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {}
    }
}
