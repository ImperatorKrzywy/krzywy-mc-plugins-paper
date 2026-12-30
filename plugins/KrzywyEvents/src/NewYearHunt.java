package pl.krzywy.events;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.persistence.PersistentDataType;

final class NewYearHunt implements Listener {
    private static final String[] NAMES = {"Miedź", "Szron"};
    private record Member(String name, int team, boolean played, boolean claimed) {}
    private record Drop(Location at, int team, long expires, boolean scored) {}

    private final KrzywyEvents plugin;
    private final NamespacedKey mark;
    private final File file;
    private final Map<UUID, Member> members = new LinkedHashMap<>();
    private final Map<String, Drop> drops = new LinkedHashMap<>();
    private final java.util.Set<UUID> spaceNotices = new java.util.HashSet<>();
    private final int[] score = new int[2];
    private Instant registration, start, end;
    private long nextWave;
    private boolean announcedStart, announcedEnd, enabled, stateError;

    NewYearHunt(KrzywyEvents plugin) {
        this.plugin = plugin;
        mark = new NamespacedKey(plugin, "new_year_hunt");
        file = new File(plugin.getDataFolder(), "polowanie-2026-27.yml");
    }

    void enable() {
        var config = plugin.getConfig();
        enabled = config.getBoolean("new-year-hunt.enabled", true);
        try {
            registration = ZonedDateTime.parse(config.getString("new-year-hunt.registration")).toInstant();
            start = ZonedDateTime.parse(config.getString("new-year-hunt.start")).toInstant();
            end = ZonedDateTime.parse(config.getString("new-year-hunt.end")).toInstant();
            if (!registration.isBefore(start) || !start.isBefore(end)) throw new IllegalArgumentException("Kolejność terminów jest nieprawidłowa.");
        } catch (RuntimeException error) {
            enabled = false;
            plugin.getLogger().warning("Polowanie wyłączone: " + error.getMessage());
        }
        try {
            load();
        } catch (RuntimeException error) {
            stateError = true;
            enabled = false;
            plugin.getLogger().severe("Przerwano wczytywanie danych Polowania: " + error.getMessage());
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 100L);
    }

    boolean visible() {
        return enabled && !stateError && !Instant.now().isBefore(registration);
    }

    void command(CommandSender sender, String[] args) {
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!(sender instanceof Player player) || !List.of("copper", "frost", "auto", "claim").contains(action)) {
            status(sender);
            return;
        }
        if (action.equals("claim")) claim(player, true);
        else join(player, action);
    }

    private boolean live(Instant now) {
        return enabled && !stateError && !now.isBefore(start) && now.isBefore(end);
    }

    private int count(int team, UUID except) {
        return (int) members.entrySet().stream().filter(entry -> !entry.getKey().equals(except)
            && entry.getValue().team == team).count();
    }

    private void join(Player player, String action) {
        Instant now = Instant.now();
        if (!enabled || stateError || now.isBefore(registration) || !now.isBefore(end)) {
            player.sendMessage("Zapisy do Polowania są zamknięte.");
            return;
        }
        UUID id = player.getUniqueId();
        Member previous = members.get(id);
        if (previous != null && !now.isBefore(start)) {
            player.sendMessage("Do końca eventu grasz dla drużyny " + NAMES[previous.team] + ".");
            return;
        }
        int copper = count(0, id), frost = count(1, id);
        int smaller = copper <= frost ? 0 : 1;
        int selected = action.equals("auto") ? smaller : action.equals("copper") ? 0 : 1;
        if ((selected == 0 ? copper > frost : frost > copper)) {
            player.sendMessage("Większa drużyna jest pełna. Wolne miejsce ma " + NAMES[smaller] + ".");
            status(player);
            return;
        }
        members.put(id, new Member(player.getName(), selected, false, false));
        if (save()) player.sendMessage("Twój wybór: " + NAMES[selected] + ".");
        else player.sendMessage("Zapis się nie udał. Polowanie wstrzymano do restartu.");
    }

    private void status(CommandSender sender) {
        Instant now = Instant.now();
        sender.sendMessage("Polowanie na Skrzynie • " + score[0] + " Miedź : " + score[1] + " Szron");
        sender.sendMessage(start == null ? "Harmonogram niedostępny."
            : now.isBefore(start) ? "Start: " + start.atZone(java.time.ZoneId.of("Europe/Warsaw"))
            : now.isBefore(end) ? "Koniec: " + end.atZone(java.time.ZoneId.of("Europe/Warsaw"))
            : "Event zakończony. Nagrodę odbierzesz przez /event hunt claim.");
        for (int i = 0; i < NAMES.length; i++) {
            int team = i;
            List<String> names = members.values().stream().filter(member -> member.team == team).map(Member::name).toList();
            sender.sendMessage(NAMES[i] + " (" + names.size() + "): " + (names.isEmpty() ? "—" : String.join(", ", names)));
        }
        if (enabled && !stateError && !now.isBefore(registration) && now.isBefore(end)) {
            sender.sendMessage(Component.text("[Miedź]").clickEvent(ClickEvent.runCommand("/event hunt copper"))
                .append(Component.text("  ")).append(Component.text("[Szron]").clickEvent(ClickEvent.runCommand("/event hunt frost")))
                .append(Component.text("  ")).append(Component.text("[Wyrównaj]").clickEvent(ClickEvent.runCommand("/event hunt auto"))));
        }
    }

    private void tick() {
        if (stateError) return;
        long now = System.currentTimeMillis();
        for (var entry : new ArrayList<>(drops.entrySet())) {
            Drop drop = entry.getValue();
            if (drop.expires <= now) expire(entry.getKey(), drop);
            if (stateError) return;
        }
        Instant time = Instant.ofEpochMilli(now);
        if (!live(time)) {
            if (enabled && !announcedEnd && !members.isEmpty() && !time.isBefore(end)) {
                announcedEnd = true;
                if (save()) Bukkit.broadcastMessage("Polowanie na Skrzynie dobiegło końca • " + score[0] + " Miedź : "
                    + score[1] + " Szron. Nagrody: /event hunt claim.");
            }
            if (enabled && !stateError && !time.isBefore(end)) {
                for (Player player : Bukkit.getOnlinePlayers()) claim(player, false);
            }
            return;
        }
        if (!announcedStart) {
            announcedStart = true;
            if (!save()) return;
            Bukkit.broadcastMessage("Polowanie na Skrzynie wystartowało! Składy i zapisy: /event hunt.");
        }
        if (now < nextWave || Bukkit.getOnlinePlayers().isEmpty()
            || count(0, null) == 0 || count(1, null) == 0) return;
        int radius = Math.clamp(plugin.getConfig().getInt("new-year-hunt.radius", 280), 16, 2000);
        Block first, second;
        try {
            first = plugin.findHuntSpot(radius, null);
            second = first == null ? null : plugin.findHuntSpot(radius, first.getLocation());
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("Wstrzymano falę Polowania: " + ex.getMessage());
            nextWave = now + 60_000L;
            return;
        }
        if (second == null) {
            nextWave = now + 60_000L;
            return;
        }
        if (ThreadLocalRandom.current().nextBoolean()) {
            Block swap = first; first = second; second = swap;
        }
        String a = UUID.randomUUID().toString(), b = UUID.randomUUID().toString();
        long expiry = Math.min(end.toEpochMilli(), now + 35 * 60_000L);
        drops.put(a, new Drop(first.getLocation(), 0, expiry, false));
        drops.put(b, new Drop(second.getLocation(), 1, expiry, false));
        nextWave = now + Math.clamp(plugin.getConfig().getInt("new-year-hunt.interval-minutes", 20), 5, 120) * 60_000L;
        if (!save()) return;
        place(first, a, 0);
        place(second, b, 1);
    }

    private void place(Block block, String id, int team) {
        block.setType(Material.CHEST, false);
        Chest chest = (Chest) block.getState();
        chest.customName(Component.text("Polowanie • " + NAMES[team]));
        chest.getPersistentDataContainer().set(mark, PersistentDataType.STRING, id);
        chest.update();
        var random = ThreadLocalRandom.current();
        var inventory = chest.getBlockInventory();
        inventory.addItem(new ItemStack(Material.EXPERIENCE_BOTTLE, random.nextInt(8, 17)),
            new ItemStack(Material.LAPIS_LAZULI, random.nextInt(10, 23)), new ItemStack(Material.BOOK, random.nextInt(3, 7)),
            new ItemStack(Material.GOLDEN_CARROT, random.nextInt(5, 11)),
            book(random.nextBoolean() ? Enchantment.UNBREAKING : Enchantment.EFFICIENCY, random.nextInt(1, 4)));
        if (random.nextInt(5) == 0) inventory.addItem(new ItemStack(Material.DIAMOND, random.nextInt(1, 3)));
        Bukkit.broadcastMessage("Polowanie • skrzynia drużyny " + NAMES[team] + " | X " + block.getX()
            + " Y " + block.getY() + " Z " + block.getZ() + " (" + block.getWorld().getName() + ")");
    }

    private ItemStack book(Enchantment enchantment, int level) {
        var item = new ItemStack(Material.ENCHANTED_BOOK);
        var meta = (EnchantmentStorageMeta) item.getItemMeta();
        meta.addStoredEnchant(enchantment, level, false);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void open(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        String id = id(event.getInventory().getHolder());
        if (id == null) return;
        Drop drop = drops.get(id);
        UUID uuid = player.getUniqueId();
        Member member = members.get(uuid);
        if (drop == null || drop.expires <= System.currentTimeMillis() || !live(Instant.now()) || member == null
            || member.team != drop.team || player.getGameMode() != org.bukkit.GameMode.SURVIVAL) {
            event.setCancelled(true);
            player.sendMessage("Skrzynię może otworzyć jej drużyna w trakcie Polowania.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void score(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        String id = id(event.getInventory().getHolder());
        Drop drop = drops.get(id);
        if (drop == null || drop.expires <= System.currentTimeMillis() || !live(Instant.now())) return;
        UUID uuid = player.getUniqueId();
        Member member = members.get(uuid);
        if (member == null || member.team != drop.team) return;
        if (!member.played) members.put(uuid, new Member(member.name, member.team, true, false));
        if (!drop.scored) {
            drops.put(id, new Drop(drop.at, drop.team, drop.expires, true));
            score[drop.team]++;
        }
        if ((!member.played || !drop.scored) && save() && !drop.scored)
            Bukkit.broadcastMessage(NAMES[drop.team] + " zdobywa punkt! Miedź " + score[0] + ":" + score[1] + " Szron.");
    }

    private void claim(Player player, boolean manual) {
        if (!enabled || stateError || Instant.now().isBefore(end)) {
            if (manual) player.sendMessage("Nagrody będą dostępne po zakończeniu Polowania.");
            return;
        }
        UUID id = player.getUniqueId();
        Member member = members.get(id);
        if (member == null || !member.played || member.claimed) {
            if (manual) player.sendMessage("Brak nagrody do odebrania. Udział zalicza otwarcie skrzyni własnej drużyny.");
            return;
        }
        if (!Bukkit.getPluginManager().isPluginEnabled("KrzywyCoins")
            || !Bukkit.getPluginManager().isPluginEnabled("KrzywyItems")) {
            if (manual) player.sendMessage("Nagrody chwilowo niedostępne.");
            return;
        }
        if (plugin.isParkourBusy(id) || plugin.isClockBusy(id) || plugin.isPvpBusy(id)) {
            if (manual) player.sendMessage("Nagrodę odbierzesz po wyjściu z bieżącej rozgrywki.");
            return;
        }
        boolean tie = score[0] == score[1];
        boolean won = score[member.team] > score[1 - member.team];
        int xpBottles = won ? 18 : tie ? 12 : 8;
        int free = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item == null || item.getType().isAir()) free++;
            else if (item.getType() == Material.EXPERIENCE_BOTTLE && !item.hasItemMeta())
                xpBottles -= Math.max(0, item.getMaxStackSize() - item.getAmount());
        }
        int needed = (won ? 3 : 2) + (xpBottles > 0 ? 1 : 0);
        if (free < needed) {
            if (manual || spaceNotices.add(id))
                player.sendMessage("Nagroda za Polowanie czeka. Zwolnij miejsce w ekwipunku, a odbierzesz ją automatycznie.");
            return;
        }
        spaceNotices.remove(id);
        members.put(id, new Member(member.name, member.team, true, true));
        if (!save()) { player.sendMessage("Nie udało się potwierdzić odbioru."); return; }
        command("krzywycoins:monety nagroda " + id + " " + (won ? 300 : tie ? 240 : 180) + " polowanie-2026-27");
        if (won) command("krzywyitems:krzywyitems hat " + player.getName() + " random");
        command("krzywyitems:krzywyitems give " + player.getName() + " " + (won ? "grzegorz_florida" : "kremowka"));
        var items = player.getInventory().addItem(book(won ? Enchantment.MENDING : Enchantment.UNBREAKING, won ? 1 : 3),
            new ItemStack(Material.EXPERIENCE_BOTTLE, won ? 18 : tie ? 12 : 8));
        for (var extra : items.values()) player.getWorld().dropItem(player.getLocation(), extra, entity -> entity.setOwner(id));
        player.sendMessage("Nagroda za Polowanie odebrana.");
    }

    private void command(String value) { Bukkit.dispatchCommand(Bukkit.getConsoleSender(), value); }

    private String id(Object holder) {
        return holder instanceof Chest chest ? chest.getPersistentDataContainer().get(mark, PersistentDataType.STRING) : null;
    }

    private boolean marked(Block block) { return block.getType() == Material.CHEST && id(block.getState()) != null; }

    @EventHandler(ignoreCancelled = true) public void breakChest(BlockBreakEvent event) {
        if (marked(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void explosion(EntityExplodeEvent event) { event.blockList().removeIf(this::marked); }
    @EventHandler(ignoreCancelled = true) public void explosion(BlockExplodeEvent event) { event.blockList().removeIf(this::marked); }

    @EventHandler(ignoreCancelled = true) public void hopper(InventoryMoveItemEvent event) {
        if (id(event.getSource().getHolder()) != null || id(event.getDestination().getHolder()) != null) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void placeNear(org.bukkit.event.block.BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (block.getType() != Material.CHEST) return;
        for (var face : List.of(org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH,
            org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST)) {
            if (marked(block.getRelative(face))) { event.setCancelled(true); return; }
        }
    }

    private void expire(String id, Drop drop) {
        var world = drop.at.getWorld();
        if (world == null || !world.isChunkLoaded(drop.at.getBlockX() >> 4, drop.at.getBlockZ() >> 4)) return;
        Block block = drop.at.getBlock();
        if (block.getType() == Material.CHEST && block.getState() instanceof Chest chest && id.equals(id(chest))) {
            for (var viewer : List.copyOf(chest.getBlockInventory().getViewers())) viewer.closeInventory();
            chest.getBlockInventory().clear();
            block.setType(Material.AIR, false);
        }
        drops.remove(id);
        save();
    }

    private void load() {
        var data = new YamlConfiguration();
        if (file.exists()) {
            try { data.load(file); }
            catch (IOException | org.bukkit.configuration.InvalidConfigurationException ex) { throw new IllegalStateException(ex); }
        }
        score[0] = data.getInt("score.copper");
        score[1] = data.getInt("score.frost");
        announcedStart = data.getBoolean("announced-start");
        announcedEnd = data.getBoolean("announced-end");
        nextWave = data.getLong("next-wave");
        var roster = data.getConfigurationSection("members");
        if (roster != null) for (String id : roster.getKeys(false)) {
            String path = "members." + id;
            int team = data.getInt(path + ".team");
            if (team != 0 && team != 1) throw new IllegalArgumentException("Nieznana drużyna.");
            members.put(UUID.fromString(id), new Member(data.getString(path + ".name", id), team,
                data.getBoolean(path + ".played"), data.getBoolean(path + ".claimed")));
        }
        var active = data.getConfigurationSection("drops");
        if (active != null) for (String id : active.getKeys(false)) {
            String path = "drops." + id;
            Location at = data.getLocation(path + ".at");
            if (at != null) drops.put(id, new Drop(at, data.getInt(path + ".team"),
                data.getLong(path + ".expires"), data.getBoolean(path + ".scored")));
        }
    }

    private boolean save() {
        var data = new YamlConfiguration();
        data.set("score.copper", score[0]);
        data.set("score.frost", score[1]);
        data.set("announced-start", announcedStart);
        data.set("announced-end", announcedEnd);
        data.set("next-wave", nextWave);
        members.forEach((id, member) -> data.createSection("members." + id,
            Map.of("name", member.name, "team", member.team, "played", member.played, "claimed", member.claimed)));
        drops.forEach((id, drop) -> data.createSection("drops." + id,
            Map.of("at", drop.at, "team", drop.team, "expires", drop.expires, "scored", drop.scored)));
        File temp = new File(file.getParentFile(), "polowanie-2026-27.tmp");
        try {
            data.save(temp);
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException ex) {
            stateError = true;
            plugin.getLogger().severe("Wstrzymano Polowanie: nie udało się zapisać " + file.getName() + ": " + ex.getMessage());
            return false;
        }
    }
}
