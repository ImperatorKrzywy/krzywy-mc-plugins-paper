package pl.krzywy.events;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

final class RecyclerLeague {
    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final List<String> BOX_TYPES = List.of("podstawowa", "lepsza", "epicka", "legendarna");
    private static final int[] COINS = {150, 100, 60, 40, 40};
    private static final int[] BOXES = {6, 4, 3, 2, 2};
    private static final long MINIMUM = 256;
    private record Entry(UUID id, String name, long points, long order) {}

    private final KrzywyEvents plugin;
    private final File file;
    private YamlConfiguration data;

    RecyclerLeague(KrzywyEvents plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "liga-kaucjomatu.yml");
        data = YamlConfiguration.loadConfiguration(file);
    }

    private LocalDate week(ZonedDateTime now) {
        return now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private ZonedDateTime closing(LocalDate monday) {
        return monday.plusDays(6).atTime(20, 0).atZone(WARSAW);
    }

    private String path(LocalDate monday) { return "tygodnie." + monday; }

    private boolean save() {
        File temp = new File(file.getParentFile(), "liga-kaucjomatu.tmp");
        try {
            data.save(temp);
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException ex) {
            plugin.getLogger().warning("Zapis Ligi Kaucjomatu: " + ex.getMessage());
            data = YamlConfiguration.loadConfiguration(file);
            return false;
        }
    }

    boolean deposit(Player player, long points) {
        ZonedDateTime now = ZonedDateTime.now(WARSAW);
        LocalDate monday = week(now);
        if (!now.isBefore(closing(monday))) return true;
        String edition = path(monday);
        String entry = edition + ".wyniki." + player.getUniqueId();
        long order = data.getLong(edition + ".kolejnosc") + 1;
        data.set(edition + ".kolejnosc", order);
        data.set(entry + ".nick", player.getName());
        data.set(entry + ".punkty", data.getLong(entry + ".punkty") + points);
        data.set(entry + ".kolejnosc", order);
        return save();
    }

    private List<Entry> ranking(String edition) {
        var section = data.getConfigurationSection(edition + ".wyniki");
        if (section == null) return List.of();
        List<Entry> entries = new ArrayList<>();
        for (String id : section.getKeys(false)) {
            entries.add(new Entry(UUID.fromString(id), section.getString(id + ".nick", id),
                section.getLong(id + ".punkty"), section.getLong(id + ".kolejnosc")));
        }
        entries.sort(Comparator.comparingLong(Entry::points).reversed().thenComparingLong(Entry::order));
        return entries;
    }

    private List<LocalDate> weeks() {
        var section = data.getConfigurationSection("tygodnie");
        if (section == null) return List.of();
        return section.getKeys(false).stream().map(LocalDate::parse).sorted().toList();
    }

    void show(CommandSender sender, boolean history) {
        ZonedDateTime now = ZonedDateTime.now(WARSAW);
        LocalDate monday = week(now);
        if (history) {
            var closed = weeks().stream().filter(date -> !now.isBefore(closing(date))).toList();
            if (closed.isEmpty()) {
                sender.sendMessage("Liga Kaucjomatu • brak zakończonych edycji.");
                return;
            }
            monday = closed.getLast();
        }
        String edition = path(monday);
        var end = closing(monday);
        if (history) sender.sendMessage("Liga Kaucjomatu • wyniki tygodnia od " + monday);
        else if (now.isBefore(end)) {
            var remaining = java.time.Duration.between(now, end);
            sender.sendMessage("Liga Kaucjomatu • finał w niedzielę o 20:00 • pozostało "
                + remaining.toDays() + " dni, " + remaining.toHoursPart() + " godz., " + remaining.toMinutesPart() + " min.");
        } else sender.sendMessage("Liga Kaucjomatu • przerwa do poniedziałku, godz. 00:00.");
        var entries = ranking(edition);
        if (entries.isEmpty()) sender.sendMessage("Brak wpłat w tej edycji.");
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            boolean own = sender instanceof Player player && entry.id().equals(player.getUniqueId());
            if (i < 10 || own) sender.sendMessage((i + 1) + ". " + entry.name() + " • " + entry.points() + " pkt"
                + (own ? " (Ty)" : ""));
            if (own && history) {
                String reward = edition + ".nagrody." + entry.id();
                int coins = data.getInt(reward + ".monety");
                if (coins > 0) sender.sendMessage(coins + " monet • " + describe(data.getStringList(reward + ".skrzynki"))
                    + (data.getBoolean(reward + ".odebrano") ? " • odebrano" : " • oczekuje na wypłatę"));
            }
        }
        sender.sendMessage("Minimum do nagrody: " + MINIMUM + " pkt.");
    }

    void tick() {
        ZonedDateTime now = ZonedDateTime.now(WARSAW);
        for (LocalDate monday : weeks()) {
            if (now.isBefore(closing(monday))) continue;
            String edition = path(monday);
            if (!data.getBoolean(edition + ".zamknieta") && !settle(edition)) return;
            var pending = data.getConfigurationSection(edition + ".oczekujacy");
            if (pending == null) continue;
            for (String id : pending.getKeys(false)) {
                Player player = Bukkit.getPlayer(UUID.fromString(id));
                if (player != null) pay(player, monday, edition);
            }
        }
    }

    private boolean settle(String edition) {
        List<Entry> entries = ranking(edition);
        for (int i = 0; i < entries.size() && entries.get(i).points() >= MINIMUM; i++) {
            Entry entry = entries.get(i);
            String reward = edition + ".nagrody." + entry.id();
            data.set(reward + ".monety", i < COINS.length ? COINS[i] : 20);
            List<String> boxes = new ArrayList<>();
            int quantity = i < BOXES.length ? BOXES[i] : 1;
            for (int n = 0; n < quantity; n++) {
                int roll = ThreadLocalRandom.current().nextInt(100);
                boxes.add(BOX_TYPES.get(roll < 65 ? 0 : roll < 90 ? 1 : roll < 99 ? 2 : 3));
            }
            data.set(reward + ".skrzynki", boxes);
            data.set(edition + ".oczekujacy." + entry.id(), true);
        }
        data.set(edition + ".zamknieta", true);
        return save();
    }

    private String describe(List<String> boxes) {
        return String.join(", ", boxes.stream().map(id -> switch (id) {
            case "podstawowa" -> "Zapas Poborowego";
            case "lepsza" -> "Kufer Kwatermistrza";
            case "epicka" -> "Skarbiec Zarządu";
            default -> "Relikwiarz Króla Krzywego";
        }).toList());
    }

    private void pay(Player player, LocalDate monday, String edition) {
        UUID id = player.getUniqueId();
        String path = edition + ".nagrody." + id;
        String award = "liga-kaucjomatu-" + monday;
        int coins = data.getInt(path + ".monety");
        List<String> boxes = data.getStringList(path + ".skrzynki");
        if (!award("KrzywyCoins", new Class<?>[] {UUID.class, int.class, String.class}, id, coins, award)
            || !award("KrzywyLootboxes", new Class<?>[] {Player.class, List.class, String.class}, player, boxes, award)) return;
        data.set(path + ".odebrano", true);
        data.set(edition + ".oczekujacy." + id, null);
        if (save()) player.sendMessage("Liga Kaucjomatu • +" + coins + " monet • skrzynki w /lootbox: " + describe(boxes));
    }

    private boolean award(String name, Class<?>[] types, Object... args) {
        var provider = Bukkit.getPluginManager().getPlugin(name);
        if (provider == null || !provider.isEnabled()) return false;
        try {
            return Boolean.TRUE.equals(provider.getClass().getMethod("grantRecyclerLeagueReward", types).invoke(provider, args));
        } catch (NoSuchMethodException ex) {
            return false;
        } catch (ReflectiveOperationException ex) {
            plugin.getLogger().warning("Nagroda Ligi Kaucjomatu w " + name + ": " + ex.getMessage());
            return false;
        }
    }
}
