package rankedsmp;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.ShulkerBox;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * The server's only Lunge III spear, held by rank #1. Every issued spear carries a serial
 * number; only the newest one is real, and older copies are deleted when a player has them.
 * Any other Lunge III spear or book is lowered to Lunge II.
 */
final class Spear implements Listener, TabExecutor {
    private static final int LEVEL = 3;

    private final RankedPlugin plugin;
    private final NamespacedKey key;
    private final File file;
    private int serial;
    private UUID issuedTo;

    Spear(RankedPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "rank_one_spear");
        this.file = new File(plugin.getDataFolder(), "spear.yml");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        serial = yaml.getInt("serial");
        String id = yaml.getString("issued-to");
        if (id != null) issuedTo = UUID.fromString(id);
    }

    boolean isSpear(ItemStack item) {
        return item != null && !item.isEmpty() && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key);
    }

    private Material material() {
        Material material = Material.matchMaterial(plugin.getConfig().getString("spear.material", "NETHERITE_SPEAR"));
        return material != null && material.name().endsWith("_SPEAR") ? material : Material.NETHERITE_SPEAR;
    }

    private ItemStack create() {
        ItemStack item = new ItemStack(material());
        var meta = item.getItemMeta();
        meta.displayName(Component.text("Champion's Spear", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text("Belongs to rank #1", NamedTextColor.GRAY)));
        meta.addEnchant(Enchantment.LUNGE, LEVEL, true);
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, serial);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isRankOne(Player player) {
        return plugin.ranks().rank(player.getUniqueId()) == 1;
    }

    /** Voids every existing copy and hands rank #1 a new one. False if there is no room. */
    private boolean issue(Player player) {
        if (player.isDead() || player.getInventory().firstEmpty() == -1) return false;
        serial++;
        issuedTo = player.getUniqueId();
        save();
        Bukkit.getOnlinePlayers().forEach(this::clean);
        player.getInventory().addItem(create());
        RankCommand.say(player, "You hold rank #1. The Champion's Spear is yours.", NamedTextColor.GOLD);
        return true;
    }

    /** Called regularly: removes stale copies and delivers the spear to a new rank #1. */
    void update(Player player) {
        if (player.isDead()) return;
        clean(player);
        if (isRankOne(player) && !player.getUniqueId().equals(issuedTo)) issue(player);
    }

    /** Forgets the old owner so that regaining #1 delivers the spear again. */
    void ranksChanged() {
        if (issuedTo != null && plugin.ranks().rank(issuedTo) != 1) {
            issuedTo = null;
            serial++;
            save();
        }
    }

    private void clean(Player player) {
        boolean owner = isRankOne(player) && player.getUniqueId().equals(issuedTo);
        clean(player.getInventory(), owner);
        clean(player.getEnderChest(), owner);
        Inventory top = player.getOpenInventory().getTopInventory();
        // Crafting grids and open containers can hold copies too
        clean(top, owner);
        ItemStack cursor = player.getItemOnCursor().clone();
        if (scrub(cursor, owner)) player.setItemOnCursor(cursor.getAmount() == 0 ? null : cursor);
        ExtraInventories.Storage storage = plugin.extra().storage(player.getUniqueId());
        if (storage == null) return;
        boolean changed = false;
        for (int i = 0; i < storage.items.length; i++) {
            ItemStack item = storage.get(i);
            if (item == null) continue;
            ItemStack copy = item.clone();
            if (scrub(copy, owner)) {
                storage.set(i, copy.getAmount() == 0 ? null : copy);
                changed = true;
            }
        }
        if (changed) plugin.extra().save(storage);
    }

    private void clean(Inventory inventory, boolean owner) {
        // Menus owned by this plugin are handled elsewhere (extra inventory) or hold only icons
        if (inventory.getHolder() instanceof ExtraInventories.Storage) return;
        ItemStack[] contents = inventory.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] == null) continue;
            ItemStack copy = contents[i].clone();
            if (scrub(copy, owner)) inventory.setItem(i, copy.getAmount() == 0 ? null : copy);
        }
    }

    /** Edits the stack (and anything stored inside it) in place. True if it changed. */
    private boolean scrub(ItemStack item, boolean owner) {
        if (item == null || item.isEmpty() || !item.hasItemMeta()) return false;
        var meta = item.getItemMeta();
        Integer number = meta.getPersistentDataContainer().get(key, PersistentDataType.INTEGER);
        if (number != null) {
            if (owner && number == serial) return false;
            item.setAmount(0);
            return true;
        }
        boolean changed = false;
        if (item.getType().name().endsWith("_SPEAR") && meta.getEnchantLevel(Enchantment.LUNGE) >= LEVEL) {
            meta.removeEnchant(Enchantment.LUNGE);
            meta.addEnchant(Enchantment.LUNGE, LEVEL - 1, false);
            changed = true;
        } else if (meta instanceof EnchantmentStorageMeta book
                && book.getStoredEnchantLevel(Enchantment.LUNGE) >= LEVEL) {
            book.removeStoredEnchant(Enchantment.LUNGE);
            book.addStoredEnchant(Enchantment.LUNGE, LEVEL - 1, false);
            changed = true;
        } else if (meta instanceof BlockStateMeta state && state.hasBlockState()
                && state.getBlockState() instanceof ShulkerBox box) {
            ItemStack[] contents = box.getInventory().getContents();
            for (ItemStack inner : contents) changed |= scrub(inner, owner);
            if (changed) {
                for (int i = 0; i < contents.length; i++) {
                    if (contents[i] != null && contents[i].getAmount() == 0) contents[i] = null;
                }
                box.getInventory().setContents(contents);
                state.setBlockState(box);
            }
        } else if (meta instanceof BundleMeta bundle) {
            List<ItemStack> contents = new ArrayList<>(bundle.getItems());
            for (ItemStack inner : contents) changed |= scrub(inner, owner);
            if (changed) {
                contents.removeIf(inner -> inner.getAmount() == 0);
                bundle.setItems(contents);
            }
        }
        if (changed) item.setItemMeta(meta);
        return changed;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (isSpear(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        ItemStack stack = event.getItem().getItemStack().clone();
        if (!(event.getEntity() instanceof Player player)) {
            if (isSpear(stack)) event.setCancelled(true);
            return;
        }
        boolean owner = isRankOne(player) && player.getUniqueId().equals(issuedTo);
        if (!scrub(stack, owner)) return;
        if (stack.getAmount() == 0) {
            event.setCancelled(true);
            event.getItem().remove();
        } else {
            event.getItem().setItemStack(stack);
        }
    }

    /** The spear never drops on death. If #1 changes hands it is replaced right after. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        if (event.getKeepInventory()) return;
        List<ItemStack> spears = event.getDrops().stream().filter(this::isSpear).toList();
        event.getDrops().removeIf(this::isSpear);
        spears.stream().filter(Objects::nonNull).forEach(event.getItemsToKeep()::add);
    }

    @EventHandler
    public void onAnvil(PrepareAnvilEvent event) {
        ItemStack result = event.getResult();
        if (result == null || isSpear(result)) return;
        ItemStack copy = result.clone();
        if (scrub(copy, false)) event.setResult(copy);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        UUID first = plugin.ranks().holder(1);
        boolean admin = sender.hasPermission("rankedsmp.admin");
        boolean self = sender instanceof Player player && player.getUniqueId().equals(first);
        if (!admin && !self) {
            RankCommand.say(sender, "Only rank #1 can use this.", NamedTextColor.RED);
            return true;
        }
        Player holder = first == null ? null : Bukkit.getPlayer(first);
        if (holder == null) {
            RankCommand.say(sender, "The rank #1 player isn't online.", NamedTextColor.RED);
        } else if (java.util.Arrays.stream(holder.getInventory().getContents()).anyMatch(this::isSpear)) {
            RankCommand.say(sender, "The spear is already in their inventory.", NamedTextColor.YELLOW);
        } else if (!issue(holder)) {
            RankCommand.say(sender, "Rank #1 needs an empty inventory slot.", NamedTextColor.RED);
        } else if (!self) {
            RankCommand.say(sender, "Spear given to " + holder.getName() + ".", NamedTextColor.GREEN);
        }
        return true;
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("serial", serial);
        yaml.set("issued-to", issuedTo == null ? null : issuedTo.toString());
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save spear.yml", e);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}
