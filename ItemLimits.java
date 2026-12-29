package rankedsmp;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.ShulkerBox;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;

/**
 * One cap per item, shared by inventory, armor, offhand, cursor, crafting grid and
 * extra inventory. Ground pickups are trimmed up front; every other source (chests,
 * crafting, trades, /give) is caught by dropping the excess right afterwards.
 */
final class ItemLimits implements Listener, TabExecutor {
    private final RankedPlugin plugin;
    private final File file;
    private final Map<Material, Integer> limits = new EnumMap<>(Material.class);

    /** A place a stack can live. */
    private interface Slot {
        ItemStack get();
        void set(ItemStack item);
    }

    ItemLimits(RankedPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "limits.yml");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String key : yaml.getKeys(false)) {
            Material material = Material.matchMaterial(key);
            if (material != null) limits.put(material, yaml.getInt(key));
        }
    }

    private boolean exempt(Player player) {
        return player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR
                || player.hasPermission("itemlimit.bypass");
    }

    /** Listed in the order excess is removed. */
    private List<Slot> slots(Player player) {
        List<Slot> slots = new ArrayList<>();
        slots.add(new Slot() {
            public ItemStack get() { return player.getItemOnCursor(); }
            public void set(ItemStack item) { player.setItemOnCursor(item); }
        });
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top instanceof CraftingInventory crafting) {
            for (int i = 0; i < crafting.getMatrix().length; i++) {
                int index = i;
                slots.add(new Slot() {
                    public ItemStack get() { return crafting.getMatrix()[index]; }
                    public void set(ItemStack item) {
                        ItemStack[] matrix = crafting.getMatrix();
                        matrix[index] = item;
                        crafting.setMatrix(matrix);
                    }
                });
            }
        }
        Inventory own = player.getInventory();
        int size = own.getSize();
        // main storage and hotbar from the end first, then armor and offhand
        for (int i = 35; i >= 0; i--) slots.add(slot(own, i));
        ExtraInventories.Storage storage = plugin.extra().storage(player.getUniqueId());
        if (storage != null) {
            for (int i = storage.items.length - 1; i >= 0; i--) {
                int index = i;
                slots.add(new Slot() {
                    public ItemStack get() { return storage.get(index); }
                    public void set(ItemStack item) { storage.set(index, item); }
                });
            }
        }
        for (int i = 36; i < size; i++) slots.add(slot(own, i));
        return slots;
    }

    private static Slot slot(Inventory inventory, int index) {
        return new Slot() {
            public ItemStack get() { return inventory.getItem(index); }
            public void set(ItemStack item) { inventory.setItem(index, item); }
        };
    }

    private boolean deep() {
        return plugin.getConfig().getBoolean("item-limits.count-inside-containers", true);
    }

    /** Plugin items that limits leave alone. */
    private boolean special(ItemStack item) {
        return plugin.hammer().isHammer(item) || plugin.spear().isSpear(item);
    }

    private int count(ItemStack item, Material material) {
        if (item == null || item.isEmpty() || special(item)) return 0;
        int total = item.getType() == material ? item.getAmount() : 0;
        if (!deep() || !item.hasItemMeta()) return total;
        var meta = item.getItemMeta();
        if (meta instanceof BlockStateMeta state && state.hasBlockState()
                && state.getBlockState() instanceof ShulkerBox box) {
            for (ItemStack inner : box.getInventory().getContents()) total += count(inner, material);
        } else if (meta instanceof BundleMeta bundle) {
            for (ItemStack inner : bundle.getItems()) total += count(inner, material);
        }
        return total;
    }

    private int total(List<Slot> slots, Material material) {
        int total = 0;
        for (Slot slot : slots) total += count(slot.get(), material);
        return total;
    }

    /** Removes up to {@code excess} of the material from the stack, including its contents. */
    private int take(ItemStack item, Material material, int excess, List<ItemStack> removed) {
        if (item == null || item.isEmpty() || special(item)) return 0;
        int taken = 0;
        if (deep() && item.hasItemMeta()) {
            var meta = item.getItemMeta();
            if (meta instanceof BlockStateMeta state && state.hasBlockState()
                    && state.getBlockState() instanceof ShulkerBox box) {
                ItemStack[] contents = box.getInventory().getContents();
                for (int i = 0; i < contents.length && taken < excess; i++) {
                    taken += take(contents[i], material, excess - taken, removed);
                    if (contents[i] != null && contents[i].getAmount() <= 0) contents[i] = null;
                }
                if (taken > 0) {
                    box.getInventory().setContents(contents);
                    state.setBlockState(box);
                    item.setItemMeta(state);
                }
            } else if (meta instanceof BundleMeta bundle) {
                List<ItemStack> contents = new ArrayList<>(bundle.getItems());
                for (int i = 0; i < contents.size() && taken < excess; i++) {
                    taken += take(contents.get(i), material, excess - taken, removed);
                }
                if (taken > 0) {
                    contents.removeIf(inner -> inner.getAmount() <= 0);
                    bundle.setItems(contents);
                    item.setItemMeta(bundle);
                }
            }
        }
        if (item.getType() == material && taken < excess) {
            int amount = Math.min(item.getAmount(), excess - taken);
            ItemStack out = item.clone();
            out.setAmount(amount);
            removed.add(out);
            item.setAmount(item.getAmount() - amount);
            taken += amount;
        }
        return taken;
    }

    void enforceAll() {
        if (!limits.isEmpty()) Bukkit.getOnlinePlayers().forEach(this::enforce);
    }

    void enforce(Player player) {
        if (limits.isEmpty() || !player.isOnline() || player.isDead() || exempt(player)) return;
        List<Slot> slots = slots(player);
        List<ItemStack> removed = new ArrayList<>();
        limits.forEach((material, limit) -> {
            int excess = total(slots, material) - limit;
            for (Slot slot : slots) {
                if (excess <= 0) break;
                ItemStack item = slot.get();
                if (count(item, material) == 0) continue;
                ItemStack changed = item.clone();
                int taken = take(changed, material, excess, removed);
                if (taken > 0) slot.set(changed.getAmount() <= 0 ? null : changed);
                excess -= taken;
            }
        });
        if (removed.isEmpty()) return;
        for (ItemStack item : removed) {
            Item drop = player.getWorld().dropItemNaturally(player.getLocation(), item);
            drop.setPickupDelay(40);
        }
        ExtraInventories.Storage storage = plugin.extra().storage(player.getUniqueId());
        if (storage != null) plugin.extra().save(storage);
        player.sendActionBar(Component.text("Item limit reached; extras were dropped.", NamedTextColor.RED));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player) || exempt(player)) return;
        Item entity = event.getItem();
        ItemStack stack = entity.getItemStack();
        Integer limit = limits.get(stack.getType());
        if (limit == null || special(stack)) return;
        int room = limit - total(slots(player), stack.getType());
        if (room >= stack.getAmount()) return;
        event.setCancelled(true);
        if (room <= 0) return;
        // Take only what fits and leave the rest on the ground
        ItemStack part = stack.clone();
        part.setAmount(room);
        int refused = player.getInventory().addItem(part).values().stream().mapToInt(ItemStack::getAmount).sum();
        int accepted = room - refused;
        if (accepted == 0) return;
        ItemStack rest = stack.clone();
        rest.setAmount(stack.getAmount() - accepted);
        entity.setItemStack(rest);
    }

    private void checkSoon(HumanEntity human) {
        if (!limits.isEmpty() && human instanceof Player player) {
            Bukkit.getScheduler().runTask(plugin, () -> enforce(player));
        }
    }

    @EventHandler public void onClick(InventoryClickEvent event) { checkSoon(event.getWhoClicked()); }
    @EventHandler public void onDrag(InventoryDragEvent event) { checkSoon(event.getWhoClicked()); }
    @EventHandler public void onCraft(CraftItemEvent event) { checkSoon(event.getWhoClicked()); }
    @EventHandler public void onClose(InventoryCloseEvent event) { checkSoon(event.getPlayer()); }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("itemlimit.admin")) {
            RankCommand.say(sender, "You don't have permission.", NamedTextColor.RED);
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("list")) {
            if (limits.isEmpty()) RankCommand.say(sender, "No item limits.", NamedTextColor.GRAY);
            limits.forEach((material, limit) -> RankCommand.say(sender, name(material) + ": " + limit, NamedTextColor.GRAY));
            return true;
        }
        if (!(sub.equals("add") && args.length == 3) && !(sub.equals("remove") && args.length == 2)) {
            RankCommand.say(sender, "/itemlimit add <item> <amount> | remove <item> | list", NamedTextColor.YELLOW);
            return true;
        }
        Material material = Material.matchMaterial(args[1]);
        if (material == null || !material.isItem() || material.isAir()) {
            RankCommand.say(sender, "Unknown item: " + args[1], NamedTextColor.RED);
            return true;
        }
        if (sub.equals("remove")) {
            if (limits.remove(material) == null) {
                RankCommand.say(sender, name(material) + " has no limit.", NamedTextColor.YELLOW);
                return true;
            }
            save();
            RankCommand.say(sender, "Removed the limit on " + name(material) + ".", NamedTextColor.GREEN);
            return true;
        }
        int amount;
        try {
            amount = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            amount = -1;
        }
        if (amount < 0) {
            RankCommand.say(sender, "The amount must be a whole number, 0 or higher.", NamedTextColor.RED);
            return true;
        }
        limits.put(material, amount);
        save();
        RankCommand.say(sender, "Players can now hold at most " + amount + " " + name(material) + ".", NamedTextColor.GREEN);
        enforceAll();
        return true;
    }

    private static String name(Material material) { return material.name().toLowerCase(Locale.ROOT); }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        limits.forEach((material, limit) -> yaml.set(name(material), limit));
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save limits.yml", e);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("itemlimit.admin")) return List.of();
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            return List.of("add", "remove", "list").stream().filter(o -> o.startsWith(typed)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("remove")) {
            return limits.keySet().stream().map(ItemLimits::name).filter(o -> o.startsWith(typed)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("add")) {
            return Arrays.stream(Material.values()).filter(m -> !m.name().startsWith("LEGACY_") && m.isItem() && !m.isAir())
                    .map(ItemLimits::name).filter(o -> o.startsWith(typed)).limit(100).toList();
        }
        return List.of();
    }
}
