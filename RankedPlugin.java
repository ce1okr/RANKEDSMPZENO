package rankedsmp;

import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

public final class RankedPlugin extends JavaPlugin {
    private RankStore ranks;
    private ExtraInventories extra;
    private ItemLimits limits;
    private Perks perks;
    private Hammer hammer;
    private Spear spear;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        ranks = new RankStore(this);
        hammer = new Hammer(this);
        extra = new ExtraInventories(this);
        spear = new Spear(this);
        limits = new ItemLimits(this);
        perks = new Perks(this);
        RankGui gui = new RankGui(this);

        for (Listener listener : new Listener[] {hammer, extra, limits, perks, gui, spear}) {
            getServer().getPluginManager().registerEvents(listener, this);
        }
        command("rankedsmp", new RankCommand(this, gui));
        command("extrainventory", extra);
        command("itemlimit", limits);
        command("spear", spear);

        if (getConfig().getBoolean("hooks.PlaceholderAPI")
                && Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new Placeholders(this).register();
        }

        Bukkit.getScheduler().runTaskTimer(this, limits::enforceAll, 10L, 10L);
        Bukkit.getScheduler().runTaskTimer(this,
                () -> Bukkit.getOnlinePlayers().forEach(spear::update), 15L, 10L);
        Bukkit.getScheduler().runTaskTimer(this, perks::updateLocator, 20L, 10L);
        Bukkit.getScheduler().runTaskTimer(this, hammer::tick, 1L, 1L);

        // Covers /reload with players already online
        Bukkit.getOnlinePlayers().forEach(this::refresh);
    }

    @Override
    public void onDisable() {
        if (extra != null) extra.shutdown();
    }

    private void command(String name, TabExecutor executor) {
        PluginCommand command = Objects.requireNonNull(getCommand(name), name);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    /** Re-applies everything that depends on a player's rank. */
    void refresh(Player player) {
        perks.apply(player);
        spear.ranksChanged();
        extra.reconcile(player);
        spear.update(player);
        limits.enforce(player);
    }

    void refreshAll() {
        Bukkit.getOnlinePlayers().forEach(this::refresh);
    }

    RankStore ranks() { return ranks; }
    ExtraInventories extra() { return extra; }
    ItemLimits limits() { return limits; }
    Hammer hammer() { return hammer; }
    Spear spear() { return spear; }
}
