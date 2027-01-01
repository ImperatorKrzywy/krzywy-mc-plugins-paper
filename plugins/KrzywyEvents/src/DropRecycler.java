package pl.krzywy.events;

import java.util.List;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

final class DropRecycler implements Listener {
    private static final String CONFIG = "kaucjomat.";
    private final KrzywyEvents plugin;
    private final NamespacedKey credit;

    DropRecycler(KrzywyEvents plugin) {
        this.plugin = plugin;
        this.credit = new NamespacedKey(plugin, "kaucjomat");
    }

    List<String> options(CommandSender sender) {
        return sender.hasPermission("krzywyevents.admin") ? List.of("set", "remove") : List.of();
    }

    void command(CommandSender sender, String[] args) {
        if (args.length == 1) {
            Location location = station();
            if (location == null) {
                sender.sendMessage("Kaucjomat nie jest jeszcze ustawiony.");
                return;
            }
            sender.sendMessage("Kaucjomat • " + location.getWorld().getName() + " | X " + location.getBlockX()
                + " Y " + location.getBlockY() + " Z " + location.getBlockZ());
            if (sender instanceof Player player) status(player);
            return;
        }
        if ("deposit".equalsIgnoreCase(args[1]) && sender instanceof Player player) {
            deposit(player);
            return;
        }
        if (!sender.hasPermission("krzywyevents.admin")) return;
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "set" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Ustaw punkt w grze, patrząc na kompostownik.");
                    return;
                }
                Block block = player.getTargetBlockExact(6);
                if (block == null || block.getType() != Material.COMPOSTER) {
                    player.sendMessage("Stań przy kompostowniku i spójrz na niego.");
                    return;
                }
                plugin.getConfig().set(CONFIG + "location", block.getLocation());
                plugin.saveConfig();
                player.sendMessage("Ustawiono Kaucjomat. Prawy klik ze stosem dropów przyjmuje cały stos.");
            }
            case "remove" -> {
                plugin.getConfig().set(CONFIG + "location", null);
                plugin.saveConfig();
                sender.sendMessage("Odłączono Kaucjomat.");
            }
            default -> sender.sendMessage("/event kaucjomat | /event kaucjomat set | /event kaucjomat remove");
        }
    }

    private Location station() {
        Location location = plugin.getConfig().getLocation(CONFIG + "location");
        return location != null && location.getWorld() != null ? location : null;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        Block block = event.getClickedBlock();
        Location location = station();
        if (block == null || location == null || block.getType() != Material.COMPOSTER
            || !block.getLocation().equals(location)) return;
        event.setCancelled(true);
        plugin.runEventCommand(event.getPlayer(), "event kaucjomat deposit");
    }

    private int threshold() { return Math.clamp(plugin.getConfig().getInt(CONFIG + "prog", 64), 1, 4096); }
    private int xp() { return Math.clamp(plugin.getConfig().getInt(CONFIG + "xp", 40), 1, 1000); }

    private int progress(Player player) {
        return Math.max(0, player.getPersistentDataContainer().getOrDefault(credit, PersistentDataType.INTEGER, 0));
    }

    private void status(Player player) {
        player.sendMessage("Kaucjomat • " + progress(player) + "/" + threshold() + " dropów • " + xp() + " punktów XP za próg.");
        player.sendMessage("Przyjmuję: " + String.join(", ", plugin.getConfig().getStringList(CONFIG + "przedmioty")) + ".");
    }

    private void deposit(Player player) {
        Location location = station();
        if (location == null || player.getWorld() != location.getWorld() || player.getLocation().distanceSquared(location) > 36
            || location.getBlock().getType() != Material.COMPOSTER) {
            player.sendMessage("Podejdź do Kaucjomatu.");
            return;
        }
        if (player.getGameMode() != org.bukkit.GameMode.SURVIVAL || plugin.isParkourBusy(player.getUniqueId())
            || plugin.isClockBusy(player.getUniqueId()) || plugin.isPvpBusy(player.getUniqueId())) {
            player.sendMessage("Kaucjomat przyjmuje przedmioty w survivalu poza rozgrywkami.");
            return;
        }
        var inventory = player.getInventory();
        var item = inventory.getItemInMainHand();
        if (item.getType().isAir()) { status(player); return; }
        boolean accepted = plugin.getConfig().getStringList(CONFIG + "przedmioty").stream()
            .map(Material::matchMaterial).anyMatch(material -> material == item.getType());
        if (!accepted || item.hasItemMeta()) {
            player.sendMessage("Kaucjomat nie przyjmuje tego przedmiotu.");
            status(player);
            return;
        }
        int amount = item.getAmount();
        int threshold = threshold();
        long total = (long) progress(player) + amount;
        int newProgress = (int) (total % threshold);
        int payout = (int) Math.min(Integer.MAX_VALUE, total / threshold * xp());
        inventory.setItemInMainHand(null);
        player.getPersistentDataContainer().set(credit, PersistentDataType.INTEGER, newProgress);
        if (payout > 0) player.giveExp(payout);
        player.sendMessage("Kaucjomat • oddano " + amount + " · +" + payout + " XP · postęp " + newProgress + "/" + threshold + ".");
    }
}
