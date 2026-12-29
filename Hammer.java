package rankedsmp;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** The HierArchy Hammer: a mace with a dash and a smash combo. */
final class Hammer implements Listener {
    private static final float SMASH_FALL = 1.5f;

    private final RankedPlugin plugin;
    private final NamespacedKey key;
    private final Map<UUID, State> states = new HashMap<>();

    private static final class State {
        int combo;
        long readyAt;
        boolean falling;
        boolean hit;
    }

    Hammer(RankedPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "hierarchy_hammer");
    }

    ItemStack create() {
        ItemStack item = new ItemStack(Material.MACE);
        var meta = item.getItemMeta();
        meta.displayName(Component.text("HierArchy Hammer", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Right click: dash", NamedTextColor.GRAY),
                Component.text("Chain smash attacks to unleash Verdict", NamedTextColor.GRAY)));
        meta.getPersistentDataContainer().set(key, PersistentDataType.BOOLEAN, true);
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    boolean isHammer(ItemStack item) {
        return item != null && item.getType() == Material.MACE && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key);
    }

    private State state(Player player) {
        return states.computeIfAbsent(player.getUniqueId(), id -> new State());
    }

    private void startCooldown(Player player, State state) {
        long millis = plugin.getConfig().getLong("hierarchy-hammer.dash-cooldown", 5000);
        state.readyAt = System.currentTimeMillis() + millis;
        player.setCooldown(Material.MACE, (int) (millis / 50));
    }

    @EventHandler
    public void onUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !isHammer(event.getItem())) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        Block clicked = event.getClickedBlock();
        if (clicked != null && clicked.getType().isInteractable()) return;
        Player player = event.getPlayer();
        State state = state(player);
        if (System.currentTimeMillis() < state.readyAt) return;
        double strength = plugin.getConfig().getDouble("hierarchy-hammer.dash-strength", 1.6);
        var velocity = player.getLocation().getDirection().multiply(strength);
        velocity.setY(Math.max(velocity.getY(), 0.35));
        player.setVelocity(velocity);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_BREEZE_WIND_BURST, 1f, 1f);
        startCooldown(player, state);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)
                || event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || !(event.getEntity() instanceof LivingEntity target) || target instanceof ArmorStand
                || !isHammer(player.getInventory().getItemInMainHand())
                || player.getFallDistance() <= SMASH_FALL || player.isGliding()) {
            return;
        }
        State state = state(player);
        state.hit = true;
        state.falling = false;
        state.combo++;
        int needed = Math.max(1, plugin.getConfig().getInt("hierarchy-hammer.verdict-hits", 4));
        if (state.combo < needed) {
            player.sendActionBar(Component.text("Smash " + state.combo + "/" + needed, NamedTextColor.GOLD));
            return;
        }
        state.combo = 0;
        event.setDamage(event.getDamage()
                * plugin.getConfig().getDouble("hierarchy-hammer.verdict-damage-multiplier", 2.0));
        player.sendActionBar(Component.text("VERDICT!", NamedTextColor.RED));
        var at = target.getLocation();
        at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
        at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.8f);
        Bukkit.getScheduler().runTask(plugin, () -> crater(player, at.getBlock()));
    }

    private void crater(Player player, Block centre) {
        if (!plugin.getConfig().getBoolean("hierarchy-hammer.block-breaking.enabled")) return;
        List<String> allowed = plugin.getConfig().getStringList("hierarchy-hammer.block-breaking.allowed-blocks");
        int radius = Math.min(8, plugin.getConfig().getInt("hierarchy-hammer.block-breaking.radius", 3));
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= 0; y++) {
                for (int z = -radius; z <= radius; z++) {
                    if (x * x + y * y + z * z > radius * radius) continue;
                    Block block = centre.getRelative(x, y, z);
                    if (!allowed.contains(block.getType().name())) continue;
                    // Lets claim and protection plugins veto the break
                    if (new BlockBreakEvent(block, player).callEvent()) block.breakNaturally();
                }
            }
        }
    }

    /** A fall of smash height that ends on the ground without a hit is a miss. */
    void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            State state = states.get(player.getUniqueId());
            if (state == null) {
                if (player.getFallDistance() <= SMASH_FALL || !isHammer(player.getInventory().getItemInMainHand())) continue;
                state = state(player);
            }
            if (player.getFallDistance() > SMASH_FALL && !player.isGliding()) {
                if (!state.falling && isHammer(player.getInventory().getItemInMainHand())) {
                    state.falling = true;
                    state.hit = false;
                }
            } else if (state.falling && (((org.bukkit.entity.Entity) player).isOnGround() || player.isInWater())) {
                state.falling = false;
                if (!state.hit) {
                    state.combo = 0;
                    startCooldown(player, state);
                }
            }
        }
    }

    @EventHandler
    public void onDeath(org.bukkit.event.entity.PlayerDeathEvent event) {
        State state = states.get(event.getEntity().getUniqueId());
        if (state != null) {
            state.combo = 0;
            state.falling = false;
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        State state = states.get(event.getPlayer().getUniqueId());
        if (state != null) {
            state.combo = 0;
            state.falling = false;
        }
    }
}
