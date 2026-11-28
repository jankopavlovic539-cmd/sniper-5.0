package com.sniper;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** Daily price history recorded by the Research scanner: itemId -> date -> {cheapest, average} (per item). */
public final class SniperHistory {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("sniper_history.json");
    private static Map<String, TreeMap<String, long[]>> data = load();

    private SniperHistory() {}

    private static Map<String, TreeMap<String, long[]>> load() {
        try {
            if (Files.exists(FILE)) {
                Map<String, TreeMap<String, long[]>> m = GSON.fromJson(Files.readString(FILE),
                        new TypeToken<Map<String, TreeMap<String, long[]>>>() {}.getType());
                if (m != null) return m;
            }
        } catch (Exception ignored) {}
        return new HashMap<>();
    }

    private static void save() {
        try { Files.writeString(FILE, GSON.toJson(data)); } catch (Exception ignored) {}
    }

    public static void record(String itemId, long low, long avg) {
        String today = LocalDate.now().toString();
        TreeMap<String, long[]> m = data.computeIfAbsent(itemId, k -> new TreeMap<>());
        long[] cur = m.get(today);
        if (cur == null) m.put(today, new long[]{low, avg});
        else { cur[0] = Math.min(cur[0], low); cur[1] = avg; }
        while (m.size() > 14) m.pollFirstEntry();
        save();
    }

    /** {cheapest, average} for the day, or null if nothing was recorded. daysAgo 0 = today. */
    public static long[] day(String itemId, int daysAgo) {
        TreeMap<String, long[]> m = data.get(itemId);
        if (m == null) return null;
        return m.get(LocalDate.now().minusDays(daysAgo).toString());
    }
}
