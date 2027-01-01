package pl.krzywy.events;

import java.util.List;
import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

final class DropRecycler implements Listener {
    private static final String CONFIG = "kaucjomat.";
    private static final Material CASING = Material.WAXED_CHISELED_COPPER;
    private final KrzywyEvents plugin;
    private BlockDisplay inlet;
    private TextDisplay sign;
    private final NamespacedKey credit;
    private final RecyclerLeague league;

    DropRecycler(KrzywyEvents plugin) {
        this.plugin = plugin;
        this.league = new RecyclerLeague(plugin);
        this.credit = new NamespacedKey(plugin, "kaucjomat");
    }

    List<String> options(CommandSender sender) {
        return sender.hasPermission("krzywyevents.admin") ? List.of("top", "history", "set", "remove") : List.of("top", "history");
    }

    void tickLeague() { league.tick(); }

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
        if ("top".equalsIgnoreCase(args[1]) || "history".equalsIgnoreCase(args[1])) {
            league.show(sender, "history".equalsIgnoreCase(args[1]));
            return;
        }
        if (!sender.hasPermission("krzywyevents.admin")) return;
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "set" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Ustaw punkt w grze, patrząc na woskowaną rzeźbioną miedź.");
                    return;
                }
                Block block = player.getTargetBlockExact(6);
                if (block == null || block.getType() != CASING) {
                    player.sendMessage("Postaw woskowaną rzeźbioną miedź i spójrz na nią.");
                    return;
                }
                if (!block.getRelative(0, 1, 0).getType().isAir()) {
                    player.sendMessage("Zostaw jeden wolny blok nad Kaucjomatem na wrzutnię.");
                    return;
                }
                clearModel();
                plugin.getConfig().set(CONFIG + "location", block.getLocation());
                plugin.saveConfig();
                refreshModel();
                player.sendMessage("Ustawiono Kaucjomat. Prawy klik ze stosem dropów przyjmuje cały stos.");
            }
            case "remove" -> {
                clearModel();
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

    void refreshModel() {
        Location location = station();
        if (location == null || !location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)
            || location.getBlock().getType() != CASING || !location.getBlock().getRelative(0, 1, 0).getType().isAir()) {
            clearModel();
            return;
        }
        if (inlet != null && inlet.isValid() && sign != null && sign.isValid()) return;
        clearModel();
        inlet = location.getWorld().spawn(location.clone().add(0, 0.94, 0), BlockDisplay.class, display -> {
            display.setPersistent(false);
            display.setBlock(Material.HOPPER.createBlockData());
        });
        sign = location.getWorld().spawn(location.clone().add(0.5, 2.03, 0.5), TextDisplay.class, display -> {
            display.setPersistent(false);
            display.setBillboard(Display.Billboard.CENTER);
            display.setShadowed(true);
            display.text(Component.text("KAUCJOMAT", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.newline())
                .append(Component.text("Dropy z mobów → XP", NamedTextColor.YELLOW)));
        });
    }

    void clearModel() {
        if (inlet != null) inlet.remove();
        if (sign != null) sign.remove();
        inlet = null;
        sign = null;
    }

    private boolean isStationBlock(Block block) {
        return block.getType() == CASING || block.getType() == Material.COMPOSTER;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        Block block = event.getClickedBlock();
        Location location = station();
        if (block == null || location == null || !isStationBlock(block)
            || !block.getLocation().equals(location)) return;
        event.setCancelled(true);
        plugin.runEventCommand(event.getPlayer(), "event kaucjomat deposit");
    }

    private int threshold() { return Math.clamp(plugin.getConfig().getInt(CONFIG + "prog", 64), 1, 4096); }
    private int xp() { return Math.clamp(plugin.getConfig().getInt(CONFIG + "xp", 40), 1, 1000); }

    private int weight(Material material) {
        return material == Material.ROTTEN_FLESH ? 2 : 1;
    }

    private int progress(Player player) {
        return Math.max(0, player.getPersistentDataContainer().getOrDefault(credit, PersistentDataType.INTEGER, 0));
    }

    private void status(Player player) {
        player.sendMessage("Kaucjomat • " + progress(player) + "/" + threshold() + " punktów • " + xp() + " punktów XP za próg.");
        String rates = plugin.getConfig().getStringList(CONFIG + "przedmioty").stream()
            .map(Material::matchMaterial)
            .filter(java.util.Objects::nonNull)
            .map(material -> material.name() + " ×" + weight(material))
            .collect(java.util.stream.Collectors.joining(", "));
        player.sendMessage("Przyjmuję: " + rates + ".");
    }

    private void deposit(Player player) {
        Location location = station();
        if (location == null || player.getWorld() != location.getWorld() || player.getLocation().distanceSquared(location) > 36
            || !isStationBlock(location.getBlock())) {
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
        if (item.getType().isAir()) {
            status(player);
            league.show(player, false);
            return;
        }
        boolean accepted = plugin.getConfig().getStringList(CONFIG + "przedmioty").stream()
            .map(Material::matchMaterial).anyMatch(material -> material == item.getType());
        if (!accepted || item.hasItemMeta()) {
            player.sendMessage("Kaucjomat nie przyjmuje tego przedmiotu.");
            status(player);
            return;
        }
        int amount = item.getAmount();
        int threshold = threshold();
        long total = (long) progress(player) + (long) amount * weight(item.getType());
        int newProgress = (int) (total % threshold);
        int payout = (int) Math.min(Integer.MAX_VALUE, total / threshold * xp());
        if (!league.deposit(player, (long) amount * weight(item.getType()))) {
            player.sendMessage("Wpłata chwilowo niedostępna. Spróbuj ponownie.");
            return;
        }
        inventory.setItemInMainHand(null);
        player.getPersistentDataContainer().set(credit, PersistentDataType.INTEGER, newProgress);
        if (payout > 0) player.giveExp(payout);
        player.sendMessage("Kaucjomat • oddano " + amount + " · +" + payout + " XP · postęp " + newProgress + "/" + threshold + ".");
    }
}
