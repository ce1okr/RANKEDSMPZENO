package rankedsmp;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scoreboard.Team;

/** Hearts, potion duration, XP, rank stealing, nametags, chat and the egg locator. */
final class Perks implements Listener {
    private static final Set<EntityPotionEffectEvent.Cause> BOOSTED = Set.of(
            EntityPotionEffectEvent.Cause.POTION_DRINK,
            EntityPotionEffectEvent.Cause.POTION_SPLASH,
            EntityPotionEffectEvent.Cause.AREA_EFFECT_CLOUD,
            EntityPotionEffectEvent.Cause.ARROW);

    private final RankedPlugin plugin;
    private final NamespacedKey heartsKey;
    private final NamespacedKey locatorKey;
    private final Map<UUID, Double> xpRemainder = new HashMap<>();

    Perks(RankedPlugin plugin) {
        this.plugin = plugin;
        this.heartsKey = new NamespacedKey(plugin, "rank_hearts");
        this.locatorKey = new NamespacedKey(plugin, "egg_locator");
    }

    private int rank(Player player) { return plugin.ranks().rank(player.getUniqueId()); }

    private static String label(int rank) { return rank == 0 ? "[UNRANKED] " : "[#" + rank + "] "; }

    void apply(Player player) {
        applyHearts(player);
        applyNametag(player);
    }

    private void applyHearts(Player player) {
        AttributeInstance health = player.getAttribute(Attribute.MAX_HEALTH);
        if (health == null) return;
        health.removeModifier(heartsKey);
        int rank = rank(player);
        if (rank > 0) {
            double bonus = plugin.ranks().hearts(rank) * 2 - 20;
            health.addModifier(new AttributeModifier(heartsKey, bonus, AttributeModifier.Operation.ADD_NUMBER));
        }
        if (!player.isDead() && player.getHealth() > health.getValue()) player.setHealth(health.getValue());
    }

    private void applyNametag(Player player) {
        if (plugin.getConfig().getBoolean("hooks.TAB")) return;
        var board = Bukkit.getScoreboardManager().getMainScoreboard();
        int rank = rank(player);
        // Team names sort the tab list: #1 first, unranked last
        String name = String.format("rsmp_%02d", rank == 0 ? 99 : rank);
        Team team = board.getTeam(name);
        if (team == null) team = board.registerNewTeam(name);
        team.prefix(Component.text(label(rank), rank == 0 ? NamedTextColor.GRAY : NamedTextColor.GOLD));
        team.addEntry(player.getName());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.refresh(event.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerPostRespawnEvent event) {
        plugin.refresh(event.getPlayer());
    }

    @EventHandler
    public void onChat(AsyncChatEvent event) {
        if (plugin.getConfig().getBoolean("hooks.TAB")) return;
        var previous = event.renderer();
        event.renderer((source, displayName, message, viewer) -> {
            // Chat is async; reading one map entry is enough here
            int rank = rank(source);
            return Component.text(label(rank), rank == 0 ? NamedTextColor.GRAY : NamedTextColor.GOLD)
                    .append(previous.render(source, displayName, message, viewer));
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPotion(EntityPotionEffectEvent event) {
        if (!(event.getEntity() instanceof Player player) || !BOOSTED.contains(event.getCause())) return;
        PotionEffect effect = event.getNewEffect();
        int rank = rank(player);
        if (effect == null || rank == 0 || effect.isInfinite() || effect.getType().isInstant()) return;
        int duration = (int) Math.round(effect.getDuration() * plugin.ranks().potionMultiplier(rank));
        event.setCancelled(true);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && !player.isDead()) player.addPotionEffect(effect.withDuration(duration));
        });
    }

    @EventHandler
    public void onXp(PlayerExpChangeEvent event) {
        Player player = event.getPlayer();
        int rank = rank(player);
        if (rank == 0 || event.getAmount() <= 0) return;
        double total = event.getAmount() * plugin.ranks().xpMultiplier(rank)
                + xpRemainder.getOrDefault(player.getUniqueId(), 0.0);
        int whole = (int) Math.floor(total + 1.0E-9);
        xpRemainder.put(player.getUniqueId(), total - whole);
        event.setAmount(whole);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        if (plugin.getConfig().getBoolean("gameplay.keep-ranks")) return;
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;
        int victimRank = rank(victim);
        int killerRank = rank(killer);
        if (victimRank == 0 || killerRank == 0 || victimRank > killerRank) return;
        plugin.ranks().set(killer.getUniqueId(), killer.getName(), victimRank);
        Bukkit.broadcast(Component.text(killer.getName() + " took rank #" + victimRank + " from "
                + victim.getName() + "!", NamedTextColor.GOLD));
        Bukkit.getScheduler().runTask(plugin, () -> {
            plugin.refresh(killer);
            plugin.refresh(victim);
        });
    }

    /** With the locator on, only Dragon Egg holders receive waypoints. */
    void updateLocator() {
        boolean enabled = plugin.getConfig().getBoolean("gameplay.dragon-egg-locator");
        for (Player player : Bukkit.getOnlinePlayers()) {
            AttributeInstance range = player.getAttribute(Attribute.WAYPOINT_RECEIVE_RANGE);
            if (range == null) continue;
            boolean holding = player.getInventory().getItemInMainHand().getType() == Material.DRAGON_EGG
                    || player.getInventory().getItemInOffHand().getType() == Material.DRAGON_EGG;
            boolean hide = enabled && !holding;
            boolean hidden = range.getModifier(locatorKey) != null;
            if (hide && !hidden) {
                range.addTransientModifier(new AttributeModifier(locatorKey, -1,
                        AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            } else if (!hide && hidden) {
                range.removeModifier(locatorKey);
            }
        }
    }
}
