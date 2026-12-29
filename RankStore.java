package rankedsmp;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** Who holds which rank. Each rank 1-20 has at most one holder. Saved to ranks.yml. */
final class RankStore {
    static final int MAX = 20;

    private final RankedPlugin plugin;
    private final File file;
    private final Map<UUID, Integer> ranks = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private boolean started;

    RankStore(RankedPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "ranks.yml");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        started = yaml.getBoolean("started");
        ConfigurationSection section = yaml.getConfigurationSection("players");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            UUID id = UUID.fromString(key);
            ranks.put(id, section.getInt(key + ".rank"));
            names.put(id, section.getString(key + ".name", "?"));
        }
    }

    /** 0 means unranked. */
    int rank(UUID id) { return ranks.getOrDefault(id, 0); }

    String name(UUID id) { return names.getOrDefault(id, "?"); }

    boolean started() { return started; }

    UUID holder(int rank) {
        for (var entry : ranks.entrySet()) {
            if (entry.getValue() == rank) return entry.getKey();
        }
        return null;
    }

    /** Gives a rank. Whoever held it takes the player's old rank, or becomes unranked. */
    void set(UUID id, String name, int rank) {
        int old = rank(id);
        UUID other = holder(rank);
        if (other != null && !other.equals(id)) {
            if (old > 0) ranks.put(other, old);
            else ranks.remove(other);
        }
        ranks.put(id, rank);
        names.put(id, name);
        save();
    }

    void remove(UUID id) {
        ranks.remove(id);
        save();
    }

    /** Random ranks for up to 20 players; everyone else is unranked. */
    void start(Map<UUID, String> players) {
        ranks.clear();
        List<Integer> pool = new ArrayList<>();
        for (int i = 1; i <= Math.min(MAX, players.size()); i++) pool.add(i);
        Collections.shuffle(pool);
        List<UUID> ids = new ArrayList<>(players.keySet());
        Collections.shuffle(ids);
        for (int i = 0; i < pool.size(); i++) {
            ranks.put(ids.get(i), pool.get(i));
            names.put(ids.get(i), players.get(ids.get(i)));
        }
        started = true;
        save();
    }

    private <T> T value(String key, int rank, T fallback, java.util.function.Function<Number, T> convert) {
        List<?> list = plugin.getConfig().getList("ranks." + key);
        if (rank < 1 || list == null || rank > list.size()) return fallback;
        return list.get(rank - 1) instanceof Number number ? convert.apply(number) : fallback;
    }

    double hearts(int rank) { return value("hearts", rank, 10.0, Number::doubleValue); }
    double potionMultiplier(int rank) { return value("potion", rank, 1.0, Number::doubleValue); }
    double xpMultiplier(int rank) { return value("xp", rank, 1.0, Number::doubleValue); }
    int extraSlots(int rank) {
        return Math.max(0, Math.min(54, value("extra-slots", rank, 0, Number::intValue)));
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("started", started);
        ranks.forEach((id, rank) -> {
            yaml.set("players." + id + ".rank", rank);
            yaml.set("players." + id + ".name", name(id));
        });
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save ranks.yml", e);
        }
    }
}
