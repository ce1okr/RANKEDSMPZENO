package rankedsmp;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

final class Placeholders extends PlaceholderExpansion {
    private final RankedPlugin plugin;

    Placeholders(RankedPlugin plugin) { this.plugin = plugin; }

    @Override public String getIdentifier() { return "rankedsmp"; }
    @Override public String getAuthor() { return "RankedSMP"; }
    @Override public String getVersion() { return "1.0.0"; }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (player == null) return "";
        RankStore ranks = plugin.ranks();
        int rank = ranks.rank(player.getUniqueId());
        return switch (params) {
            case "rank" -> rank == 0 ? "UNRANKED" : String.valueOf(rank);
            case "rank_formatted" -> rank == 0 ? "UNRANKED" : "#" + rank;
            case "hearts" -> String.valueOf(ranks.hearts(rank));
            case "extra_slots" -> String.valueOf(ranks.extraSlots(rank));
            default -> null;
        };
    }
}
