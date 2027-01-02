package pl.krzywy.events;

import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

final class EventRewards {
    private EventRewards() {}

    static boolean coins(UUID player, int amount, String award) {
        return grant("KrzywyCoins", new Class<?>[] {UUID.class, int.class, String.class}, player, amount, award);
    }

    static boolean boxes(Player player, List<String> boxes, String award) {
        return grant("KrzywyLootboxes", new Class<?>[] {Player.class, List.class, String.class}, player, boxes, award);
    }

    static boolean items(Player player, List<String> items, String award) {
        return grant("KrzywyCoins", "grantHordeItems", new Class<?>[] {Player.class, List.class, String.class}, player, items, award);
    }

    private static boolean grant(String plugin, Class<?>[] types, Object... args) {
        return grant(plugin, "grantRecyclerLeagueReward", types, args);
    }

    private static boolean grant(String plugin, String method, Class<?>[] types, Object... args) {
        var provider = Bukkit.getPluginManager().getPlugin(plugin);
        if (provider == null || !provider.isEnabled()) return false;
        try {
            return Boolean.TRUE.equals(provider.getClass().getMethod(method, types).invoke(provider, args));
        } catch (NoSuchMethodException ex) {
            return false;
        } catch (ReflectiveOperationException ex) {
            Bukkit.getLogger().warning("Nagroda eventowa (" + plugin + "): " + ex.getMessage());
            return false;
        }
    }
}
