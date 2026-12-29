package rankedsmp;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

/**
 * Slots 0-19 are ranks 1-20, slot 26 removes a rank, rows 4-6 list unranked players.
 * Click a head to pick it up, then click where it should go. No real items ever move.
 */
final class RankGui implements Listener {
    private static final int REMOVE = 26;
    private static final int UNRANKED_START = 27;

    private final RankedPlugin plugin;

    RankGui(RankedPlugin plugin) { this.plugin = plugin; }

    private static final class Menu implements InventoryHolder {
        private Inventory inventory;
        private final Map<Integer, UUID> players = new HashMap<>();
        private UUID selected;

        @Override
        public Inventory getInventory() { return inventory; }
    }

    void open(Player admin) {
        Menu menu = new Menu();
        menu.inventory = Bukkit.createInventory(menu, 54, Component.text("Manage Ranks"));
        draw(menu);
        admin.openInventory(menu.inventory);
    }

    private void draw(Menu menu) {
        menu.inventory.clear();
        menu.players.clear();
        RankStore ranks = plugin.ranks();
        for (int rank = 1; rank <= RankStore.MAX; rank++) {
            UUID id = ranks.holder(rank);
            if (id == null) {
                menu.inventory.setItem(rank - 1, icon(Material.GRAY_STAINED_GLASS_PANE, "#" + rank + " (empty)"));
            } else {
                put(menu, rank - 1, id, "#" + rank + " " + ranks.name(id));
            }
        }
        menu.inventory.setItem(REMOVE, icon(Material.BARRIER, "Remove rank (select a player first)"));
        int slot = UNRANKED_START;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (slot >= 54) break;
            if (ranks.rank(player.getUniqueId()) == 0) {
                put(menu, slot++, player.getUniqueId(), "Unranked: " + player.getName());
            }
        }
    }

    private void put(Menu menu, int slot, UUID id, String label) {
        ItemStack head = icon(Material.PLAYER_HEAD, id.equals(menu.selected) ? "> " + label + " <" : label);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setOwningPlayer(Bukkit.getOfflinePlayer(id));
        head.setItemMeta(meta);
        menu.inventory.setItem(slot, head);
        menu.players.put(slot, id);
    }

    private ItemStack icon(Material material, String name) {
        ItemStack item = new ItemStack(material);
        var meta = item.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("Click a player, then a rank", NamedTextColor.GRAY));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private String nameOf(UUID id) {
        Player online = Bukkit.getPlayer(id);
        return online != null ? online.getName() : plugin.ranks().name(id);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        event.setCancelled(true);
        if (!event.getWhoClicked().hasPermission("rankedsmp.admin")) return;
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= 54) return;

        UUID clicked = menu.players.get(slot);
        if (menu.selected == null) {
            menu.selected = clicked;
        } else {
            UUID moving = menu.selected;
            menu.selected = null;
            if (slot < RankStore.MAX) {
                plugin.ranks().set(moving, nameOf(moving), slot + 1);
            } else if (slot == REMOVE) {
                plugin.ranks().remove(moving);
            } else if (clicked != null && plugin.ranks().rank(moving) > 0) {
                plugin.ranks().set(clicked, nameOf(clicked), plugin.ranks().rank(moving));
            }
            // Next tick: refreshing can close inventories, which is unsafe inside a click event
            Bukkit.getScheduler().runTask(plugin, plugin::refreshAll);
        }
        draw(menu);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Menu) event.setCancelled(true);
    }
}
