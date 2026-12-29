package rankedsmp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** Per-player storage. While the menu is open it is the live copy; otherwise the array is. */
final class ExtraInventories implements Listener, TabExecutor {
    private static final int SIZE = 54;

    private final RankedPlugin plugin;
    private final Map<UUID, Storage> cache = new HashMap<>();

    final class Storage implements InventoryHolder {
        final UUID owner;
        final ItemStack[] items = new ItemStack[SIZE];
        private Inventory view;
        private int openSlots;

        Storage(UUID owner) { this.owner = owner; }

        @Override
        public Inventory getInventory() { return view; }

        ItemStack get(int slot) {
            return view != null && slot < openSlots ? view.getItem(slot) : items[slot];
        }

        void set(int slot, ItemStack item) {
            items[slot] = item;
            if (view != null && slot < openSlots) view.setItem(slot, item);
        }

        private void sync() {
            if (view == null) return;
            for (int i = 0; i < openSlots; i++) {
                ItemStack item = view.getItem(i);
                items[i] = item == null ? null : item.clone();
            }
        }
    }

    ExtraInventories(RankedPlugin plugin) { this.plugin = plugin; }

    private Path path(UUID id) {
        return plugin.getDataFolder().toPath().resolve("inventories").resolve(id + ".dat");
    }

    /** Returns null if the saved file can't be read, so it is never overwritten. */
    Storage storage(UUID id) {
        Storage storage = cache.get(id);
        if (storage != null) return storage;
        storage = new Storage(id);
        Path file = path(id);
        if (Files.exists(file)) {
            try {
                ItemStack[] saved = ItemStack.deserializeItemsFromBytes(Files.readAllBytes(file));
                for (int i = 0; i < Math.min(SIZE, saved.length); i++) {
                    storage.items[i] = saved[i] == null || saved[i].isEmpty() ? null : saved[i];
                }
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().log(Level.SEVERE, "Could not read " + file, e);
                return null;
            }
        }
        cache.put(id, storage);
        return storage;
    }

    void save(Storage storage) {
        storage.sync();
        Path file = path(storage.owner);
        try {
            Files.createDirectories(file.getParent());
            ItemStack[] copy = Arrays.stream(storage.items)
                    .map(item -> item == null ? ItemStack.empty() : item)
                    .toArray(ItemStack[]::new);
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temp, ItemStack.serializeItemsAsBytes(copy));
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save " + file, e);
        }
    }

    private int slots(Player player) {
        return plugin.ranks().extraSlots(plugin.ranks().rank(player.getUniqueId()));
    }

    void open(Player player) {
        int slots = slots(player);
        if (slots == 0) {
            RankCommand.say(player, "Only ranks 1-10 have an extra inventory.", NamedTextColor.RED);
            return;
        }
        reconcile(player);
        Storage storage = storage(player.getUniqueId());
        if (storage == null) {
            RankCommand.say(player, "Your extra inventory failed to load. Tell an admin.", NamedTextColor.RED);
            return;
        }
        int size = (slots + 8) / 9 * 9;
        Inventory view = Bukkit.createInventory(storage, size, Component.text("Extra Inventory"));
        for (int i = 0; i < size; i++) {
            view.setItem(i, i < slots ? storage.items[i] : filler());
        }
        player.openInventory(view);
        // Attach only after opening, so closing an older view can't overwrite this one
        storage.view = view;
        storage.openSlots = slots;
    }

    private ItemStack filler() {
        ItemStack pane = new ItemStack(Material.BLACK_STAINED_GLASS_PANE);
        var meta = pane.getItemMeta();
        meta.displayName(Component.text("Locked", NamedTextColor.DARK_GRAY));
        pane.setItemMeta(meta);
        return pane;
    }

    /** Hands back anything stored in slots the player's rank no longer covers. */
    void reconcile(Player player) {
        if (player.isDead()) return; // runs again on respawn
        Storage storage = storage(player.getUniqueId());
        if (storage == null) return;
        int slots = slots(player);
        if (storage.view != null && storage.openSlots != slots) close(player, storage);
        boolean changed = false;
        for (int i = slots; i < SIZE; i++) {
            ItemStack item = storage.items[i];
            if (item == null) continue;
            storage.items[i] = null;
            player.getInventory().addItem(item).values()
                    .forEach(left -> player.getWorld().dropItem(player.getLocation(), left));
            changed = true;
        }
        if (changed) {
            save(storage);
            RankCommand.say(player, "Your extra inventory shrank; the items were returned to you.", NamedTextColor.YELLOW);
        }
    }

    private void close(Player player, Storage storage) {
        Inventory view = storage.view;
        if (view == null) return;
        save(storage);
        storage.view = null;
        if (player.getOpenInventory().getTopInventory().equals(view)) player.closeInventory();
    }

    void shutdown() {
        for (Storage storage : cache.values()) {
            Player player = Bukkit.getPlayer(storage.owner);
            if (player != null) close(player, storage);
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Storage storage)) return;
        int slot = event.getRawSlot();
        if (slot >= storage.openSlots && slot < event.getView().getTopInventory().getSize()) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof Storage storage && event.getInventory().equals(storage.view)) {
            save(storage);
            storage.view = null;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Storage storage = cache.remove(event.getPlayer().getUniqueId());
        if (storage != null) save(storage);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) open(player);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}
