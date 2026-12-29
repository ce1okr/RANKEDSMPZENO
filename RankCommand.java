package rankedsmp;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

final class RankCommand implements TabExecutor {
    private final RankedPlugin plugin;
    private final RankGui gui;

    RankCommand(RankedPlugin plugin, RankGui gui) {
        this.plugin = plugin;
        this.gui = gui;
    }

    static void say(CommandSender to, String text, NamedTextColor color) {
        to.sendMessage(Component.text(text, color));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("help")) {
            help(sender);
            return true;
        }
        if (!sender.hasPermission("rankedsmp.admin")) {
            say(sender, "You don't have permission.", NamedTextColor.RED);
            return true;
        }
        switch (sub) {
            case "start" -> start(sender, args);
            case "manage" -> {
                if (sender instanceof Player player) gui.open(player);
                else say(sender, "Only players can open the menu.", NamedTextColor.RED);
            }
            case "rank" -> rank(sender, args);
            case "give" -> give(sender, args);
            default -> help(sender);
        }
        return true;
    }

    private void start(CommandSender sender, String[] args) {
        if (plugin.ranks().started() && !(args.length > 1 && args[1].equalsIgnoreCase("confirm"))) {
            say(sender, "Already started. '/rankedsmp start confirm' reshuffles every rank.", NamedTextColor.YELLOW);
            return;
        }
        Map<UUID, String> players = new HashMap<>();
        Bukkit.getOnlinePlayers().forEach(p -> players.put(p.getUniqueId(), p.getName()));
        plugin.ranks().start(players);
        plugin.refreshAll();
        Bukkit.broadcast(Component.text("Ranked SMP has started! Ranks have been assigned.", NamedTextColor.GOLD));
    }

    private void rank(CommandSender sender, String[] args) {
        if (args.length < 3) {
            help(sender);
            return;
        }
        OfflinePlayer target = Bukkit.getPlayerExact(args[2]);
        if (target == null) target = Bukkit.getOfflinePlayerIfCached(args[2]);
        if (target == null) {
            say(sender, "That player has never joined.", NamedTextColor.RED);
            return;
        }
        String name = target.getName() == null ? args[2] : target.getName();
        if (args[1].equalsIgnoreCase("remove")) {
            plugin.ranks().remove(target.getUniqueId());
            say(sender, name + " is now unranked.", NamedTextColor.GREEN);
        } else if (args[1].equalsIgnoreCase("set") && args.length > 3) {
            int rank;
            try {
                rank = Integer.parseInt(args[3]);
            } catch (NumberFormatException e) {
                rank = 0;
            }
            if (rank < 1 || rank > RankStore.MAX) {
                say(sender, "Rank must be 1-20.", NamedTextColor.RED);
                return;
            }
            plugin.ranks().set(target.getUniqueId(), name, rank);
            say(sender, name + " is now rank #" + rank + ".", NamedTextColor.GREEN);
        } else {
            help(sender);
            return;
        }
        plugin.refreshAll();
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3 || !args[1].equalsIgnoreCase("mace")) {
            help(sender);
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            say(sender, "That player isn't online.", NamedTextColor.RED);
            return;
        }
        target.getInventory().addItem(plugin.hammer().create()).values()
                .forEach(left -> target.getWorld().dropItem(target.getLocation(), left));
        say(sender, "Gave the HierArchy Hammer to " + target.getName() + ".", NamedTextColor.GREEN);
    }

    private void help(CommandSender sender) {
        say(sender, "--- Ranked SMP ---", NamedTextColor.GOLD);
        say(sender, "/extrainventory (/ei) - your extra inventory (ranks 1-10)", NamedTextColor.GRAY);
        if (!sender.hasPermission("rankedsmp.admin")) return;
        for (String line : new String[] {
                "/rankedsmp start - assign random ranks",
                "/rankedsmp manage - rank menu",
                "/rankedsmp rank set <player> <1-20>",
                "/rankedsmp rank remove <player>",
                "/rankedsmp give mace <player>",
                "/spear - give rank #1 the spear again",
                "/itemlimit add <item> <amount> | remove <item> | list"}) {
            say(sender, line, NamedTextColor.GRAY);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = List.of();
        if (!sender.hasPermission("rankedsmp.admin")) {
            if (args.length == 1) options = List.of("help");
        } else if (args.length == 1) {
            options = List.of("help", "start", "manage", "rank", "give");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("rank")) {
            options = List.of("set", "remove");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            options = List.of("mace");
        } else if (args.length == 3) {
            return null; // player names
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.startsWith(typed)).toList();
    }
}
