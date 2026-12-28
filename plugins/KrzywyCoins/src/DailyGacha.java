package pl.krzywy.coins;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

final class DailyGacha implements org.bukkit.command.TabExecutor, Listener {
    private static final long[] COINS = {15, 20, 25, 30, 40, 50, 75};
    private static final int PITY = 10;
    private static final int RARE_PERCENT = 5;
    private record Reward(Material material, int amount, String name) {
        ItemStack item() { return new ItemStack(material, amount); }
    }

    private static final List<Reward> REGULAR = List.of(
        new Reward(Material.IRON_INGOT, 12, "12 × sztabka żelaza"),
        new Reward(Material.GOLDEN_CARROT, 16, "16 × złota marchewka"),
        new Reward(Material.EXPERIENCE_BOTTLE, 8, "8 × butelka doświadczenia"),
        new Reward(Material.DIAMOND, 2, "2 × diament")
    );
    private static final List<Reward> RARE = List.of(
        new Reward(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 1, "Szablon ulepszenia netherytowego"),
        new Reward(Material.NETHERITE_SCRAP, 2, "2 × odłamek netherytu"),
        new Reward(Material.ENCHANTED_GOLDEN_APPLE, 1, "Zaklęte złote jabłko")
    );

    private record Progress(String claimed, int day, int tickets, int misses) {
        static final Progress EMPTY = new Progress("", 0, 0, 0);
    }
    private record View(Inventory inventory, boolean calendar) {}
    private final KrzywyCoins plugin;
    private final Map<UUID, Progress> progress = new HashMap<>();
    private final Map<UUID, View> views = new HashMap<>();

    DailyGacha(KrzywyCoins plugin) { this.plugin = plugin; }

    void load(ConfigurationSection section) {
        if (section == null) return;
        for (String id : section.getKeys(false)) {
            try {
                var player = section.getConfigurationSection(id);
                if (player == null) continue;
                progress.put(UUID.fromString(id), new Progress(player.getString("odebrano", ""),
                    Math.clamp(player.getInt("dzien"), 0, COINS.length - 1),
                    Math.max(0, player.getInt("bilety")), Math.clamp(player.getInt("pity"), 0, PITY - 1)));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Pominięto błędny UUID kalendarza " + id);
            }
        }
    }

    void save(ConfigurationSection section) {
        progress.forEach((id, state) -> section.createSection(id.toString(), Map.of(
            "odebrano", state.claimed(), "dzien", state.day(), "bilety", state.tickets(), "pity", state.misses())));
    }

    long requiredSeconds() {
        return Math.clamp(plugin.getConfig().getLong("kalendarz.aktywne-minuty", 20), 1, 1440) * 60;
    }

    void notifyReady(Player player, LocalDate today, long seconds) {
        if (seconds == requiredSeconds() && !today.toString().equals(state(player).claimed()))
            player.sendMessage("Nagroda za dzisiejszą grę czeka. Wpisz /codzienna.");
    }

    private Progress state(Player player) { return progress.getOrDefault(player.getUniqueId(), Progress.EMPTY); }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) return true;

        menu(player, command.getName().equals("codzienna"));
        return true;
    }

    private void menu(Player player, boolean calendar) {
        Progress state = state(player);
        Inventory inventory = Bukkit.createInventory(null, 27, Component.text(calendar ? "Kalendarz gry" : "Losowanie biletowe"));
        if (calendar) {
            for (int i = 0; i < COINS.length; i++) {
                Material material = i == state.day() ? Material.LIME_DYE : Material.PAPER;
                inventory.setItem(i + 10, icon(material,
                    "Dzień " + (i + 1) + " · " + COINS[i] + " monet · " + tickets(i) + " bilet(y)"));
            }
            String date = plugin.today().toString();
            long seconds = plugin.activeToday(player.getUniqueId());
            String action = date.equals(state.claimed()) ? "Dzisiejsza nagroda już odebrana"
                : seconds < requiredSeconds() ? "Aktywna gra: " + seconds / 60 + "/" + requiredSeconds() / 60 + " min"
                : "Odbierz dzisiejszą nagrodę";
            inventory.setItem(22, icon(Material.CHEST, action));
            inventory.setItem(26, icon(Material.NETHER_STAR, "Przejdź do losowania"));
        } else {
            inventory.setItem(4, icon(Material.PAPER, "Bilety: " + state.tickets()));
            inventory.setItem(13, icon(Material.ENDER_CHEST, "Losuj za 1 bilet"));
            inventory.setItem(22, icon(Material.GOLD_INGOT,
                "Rzadka: 5% · gwarancja najpóźniej za " + (PITY - state.misses()) + " los."));
            inventory.setItem(26, icon(Material.CLOCK, "Wróć do kalendarza"));
        }
        show(player, new View(inventory, calendar));
    }

    private int tickets(int day) { return day == COINS.length - 1 ? 3 : 1; }

    private void claim(Player player) {
        UUID id = player.getUniqueId();
        Progress before = state(player);
        String date = plugin.today().toString();
        if (date.equals(before.claimed()) || plugin.activeToday(id) < requiredSeconds()) {
            menu(player, true);
            return;
        }
        long balance = plugin.getBalance(id);
        long amount = COINS[before.day()];
        int tickets = tickets(before.day());
        if (balance > Long.MAX_VALUE - amount || before.tickets() > Integer.MAX_VALUE - tickets) {
            player.sendMessage("Osiągnięto limit salda lub biletów.");
            return;
        }
        progress.put(id, new Progress(date, (before.day() + 1) % COINS.length, before.tickets() + tickets, before.misses()));
        plugin.setShopBalance(id, balance + amount);
        if (!plugin.saveData()) {
            progress.put(id, before);
            plugin.setShopBalance(id, balance);
            player.sendMessage("Zapis się nie udał. Spróbuj ponownie.");
            return;
        }
        player.sendMessage("Nagroda dzienna: " + amount + " monet i " + tickets + " bilet(y).");
        menu(player, true);
    }

    private void roll(Player player) {
        UUID id = player.getUniqueId();
        Progress before = state(player);
        if (before.tickets() == 0) {
            player.sendMessage("Bilety zdobędziesz w /codzienna.");
            return;
        }
        var random = ThreadLocalRandom.current();
        boolean rare = before.misses() == PITY - 1 || random.nextInt(100) < RARE_PERCENT;
        List<Reward> pool = rare ? RARE : REGULAR;
        Reward reward = pool.get(random.nextInt(pool.size()));
        progress.put(id, new Progress(before.claimed(), before.day(), before.tickets() - 1, rare ? 0 : before.misses() + 1));
        String delivery = plugin.addGachaDelivery(player, reward.item());
        if (!plugin.saveData()) {
            progress.put(id, before);
            plugin.removeGachaDelivery(player, delivery);
            player.sendMessage("Zapis się nie udał. Bilet wrócił na konto.");
            return;
        }
        Inventory result = Bukkit.createInventory(null, 27, Component.text("Wynik losowania"));
        View view = new View(result, false);
        show(player, view);
        for (int frame = 0; frame < 8; frame++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (views.get(id) != view) return;
                List<Reward> previews = random.nextBoolean() ? RARE : REGULAR;
                result.setItem(13, previews.get(random.nextInt(previews.size())).item());
            }, frame * 4L + 1);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline())
                player.sendMessage((rare ? "Rzadka nagroda! " : "Nagroda: ") + reward.name() + " • odbierz przez /sklep odbior.");
            if (views.get(id) == view) {
                result.setItem(13, reward.item());
                result.setItem(26, icon(Material.ARROW, "Wróć do losowania"));
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);
            }
        }, 36);
    }

    private ItemStack icon(Material material, String name) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta(meta -> meta.displayName(Component.text(name)));
        return stack;
    }

    private void show(Player player, View view) {
        player.openInventory(view.inventory());
        views.put(player.getUniqueId(), view);
    }

    @EventHandler public void click(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        View view = views.get(player.getUniqueId());
        if (view == null || view.inventory() != event.getView().getTopInventory()) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != view.inventory() || !event.getClick().isLeftClick()) return;
        int slot = event.getRawSlot();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (views.get(player.getUniqueId()) != view) return;
            if (event.getView().title().equals(Component.text("Wynik losowania"))) {
                if (slot == 26 && view.inventory().getItem(26) != null) menu(player, false);
            } else if (slot == 26) menu(player, !view.calendar());
            else if (view.calendar() && slot == 22) claim(player);
            else if (!view.calendar() && slot == 13) roll(player);
        });
    }

    @EventHandler public void drag(InventoryDragEvent event) {
        View view = views.get(event.getWhoClicked().getUniqueId());
        if (view != null && view.inventory() == event.getView().getTopInventory()) event.setCancelled(true);
    }

    @EventHandler public void close(InventoryCloseEvent event) {
        View view = views.get(event.getPlayer().getUniqueId());
        if (view != null && view.inventory() == event.getInventory()) views.remove(event.getPlayer().getUniqueId());
    }

    void closeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (views.remove(player.getUniqueId()) != null) player.closeInventory();
        }
    }
}
