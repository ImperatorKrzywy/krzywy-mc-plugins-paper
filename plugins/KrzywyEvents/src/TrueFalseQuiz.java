package pl.krzywy.events;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

final class TrueFalseQuiz implements Listener {
    private static final int X = 640, Y = 90, Z = 0;
    private static final long[] PLACE = {500, 350, 250, 150, 150};
    private enum Phase { SIGNUP, QUESTION, REVEAL, DROP, PAUSE }
    private record Question(String category, String difficulty, boolean answer, String text) {}
    private static final class Entry {
        final Location previous;
        final boolean collidable;
        boolean alive = true;
        Boolean choice;
        boolean participated;
        int points;
        int bonus;
        Entry(Player player) { previous = player.getLocation(); collidable = player.isCollidable(); }
    }

    private final KrzywyEvents plugin;
    private final File file;
    private final List<Question> bank = new ArrayList<>();
    private final Map<UUID, Entry> players = new LinkedHashMap<>();
    private List<Question> session = List.of();
    private World world;
    private Phase phase;
    private long deadline, run;
    private int index, rounds, perRound;
    private int answerSeconds;
    private long shownSeconds = -1;
    private boolean moving;

    TrueFalseQuiz(KrzywyEvents plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "quiz-pytania.yml");
    }

    void enable() {
        if (!file.exists()) plugin.saveResource(file.getName(), false);
        var config = YamlConfiguration.loadConfiguration(file);
        for (var entry : config.getMapList("questions")) {
            if (entry.get("answer") instanceof Boolean answer && entry.get("text") instanceof String text)
                bank.add(new Question(String.valueOf(entry.get("category")), String.valueOf(entry.get("difficulty")), answer, text));
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L, 5L);
    }

    boolean busy(UUID id) { return players.containsKey(id); }
    boolean accepting() { return phase == Phase.SIGNUP && System.currentTimeMillis() < deadline; }

    List<String> suggest(CommandSender sender, String[] args) {
        boolean admin = sender.hasPermission("krzywyevents.admin");
        if (args.length == 2) return admin
            ? List.of("join", "leave", "true", "false", "start", "stop", "add", "questions", "set", "remove")
            : List.of("join", "leave", "true", "false");
        if (!admin) return List.of();
        if (args.length == 3 && args[1].equalsIgnoreCase("start"))
            return bank.stream().map(Question::category).distinct().sorted().toList();
        if (args.length == 3 && args[1].equalsIgnoreCase("add")) {
            var options = new ArrayList<>(List.of("true", "false"));
            bank.stream().map(Question::category).distinct().sorted().forEach(options::add);
            return options;
        }
        if (args[1].equalsIgnoreCase("add") && args.length == 4) return List.of("easy", "hard");
        if (args[1].equalsIgnoreCase("add") && args.length == 5) return List.of("true", "false");
        return List.of();
    }

    void command(CommandSender sender, String[] args) {
        String action = args.length < 2 ? "help" : args[1].toLowerCase(Locale.ROOT);
        if (sender instanceof Player player) {
            switch (action) {
                case "join" -> { join(player); return; }
                case "leave" -> { leave(player); return; }
                case "true", "false" -> { answer(player, action.equals("true")); return; }
            }
        }
        if (!sender.hasPermission("krzywyevents.admin")) {
            sender.sendMessage("/event quiz join | /event quiz leave");
            return;
        }
        try {
            switch (action) {
                case "start" -> start(args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "",
                    args.length >= 4 ? Integer.parseInt(args[3]) : 3);
                case "stop" -> stop(false);
                case "add" -> {
                    boolean shortForm = args.length >= 4 && args[2].matches("true|false");
                    if (!shortForm && (args.length < 6 || !args[2].matches("[a-zA-Z0-9_-]{1,24}")
                        || !args[3].matches("easy|hard") || !args[4].matches("true|false"))) {
                        sender.sendMessage("/event quiz add [kategoria easy|hard] <true|false> <treść>");
                        return;
                    }
                    int answerIndex = shortForm ? 2 : 4;
                    String text = String.join(" ", java.util.Arrays.copyOfRange(args, answerIndex + 1, args.length)).strip();
                    if (text.isEmpty() || text.length() > 200) throw new IllegalArgumentException("Treść musi mieć od 1 do 200 znaków.");
                    bank.add(new Question(shortForm ? "ogolna" : args[2].toLowerCase(Locale.ROOT),
                        shortForm ? "easy" : args[3], Boolean.parseBoolean(args[answerIndex]), text));
                    if (!save()) {
                        bank.removeLast();
                        throw new IllegalArgumentException("Zapis pytania się nie udał.");
                    }
                    sender.sendMessage("Zapisano pytanie #" + bank.size() + ".");
                }
                case "questions" -> {
                    int page = args.length >= 3 ? Integer.parseInt(args[2]) : 1;
                    if (page < 1 || page > Math.max(1, (bank.size() + 7) / 8))
                        throw new IllegalArgumentException("Nie ma takiej strony.");
                    for (int i = (page - 1) * 8; i < Math.min(page * 8, bank.size()); i++) {
                        Question q = bank.get(i);
                        sender.sendMessage("#" + (i + 1) + " [" + q.category + "/" + q.difficulty + ", "
                            + q.answer + "] " + q.text);
                    }
                }
                case "set" -> {
                    if (args.length < 4 || !args[3].matches("true|false"))
                        throw new IllegalArgumentException("/event quiz set <numer> <true|false> [nowa treść]");
                    int pos = Integer.parseInt(args[2]) - 1;
                    if (pos < 0 || pos >= bank.size()) throw new IllegalArgumentException("Nie ma takiego pytania.");
                    Question old = bank.get(pos);
                    String text = args.length == 4 ? old.text
                        : String.join(" ", java.util.Arrays.copyOfRange(args, 4, args.length)).strip();
                    if (text.isEmpty() || text.length() > 200) throw new IllegalArgumentException("Treść musi mieć od 1 do 200 znaków.");
                    bank.set(pos, new Question(old.category, old.difficulty, Boolean.parseBoolean(args[3]), text));
                    if (!save()) {
                        bank.set(pos, old);
                        throw new IllegalArgumentException("Zapis nie powiódł się.");
                    }
                    sender.sendMessage("Zmieniono pytanie #" + (pos + 1) + ".");
                }
                case "remove" -> {
                    if (args.length != 3) throw new IllegalArgumentException("/event quiz remove <numer>");
                    int pos = Integer.parseInt(args[2]) - 1;
                    if (pos < 0 || pos >= bank.size()) throw new IllegalArgumentException("Nie ma takiego pytania.");
                    Question old = bank.remove(pos);
                    if (!save()) {
                        bank.add(pos, old);
                        throw new IllegalArgumentException("Zapis nie powiódł się.");
                    }
                    sender.sendMessage("Usunięto pytanie.");
                }
                default -> sender.sendMessage("/event quiz start [kategoria] [rundy] | add | questions [strona] | set | remove | stop");
            }
        } catch (IllegalArgumentException ex) { sender.sendMessage(ex.getMessage()); }
    }

    private boolean save() {
        var config = new YamlConfiguration();
        config.set("questions", bank.stream().map(q -> Map.of(
            "category", q.category, "difficulty", q.difficulty, "answer", q.answer, "text", q.text)).toList());
        File tmp = new File(file.getParentFile(), "quiz-pytania.tmp");
        try {
            config.save(tmp);
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException ex) {
            plugin.getLogger().warning("Nie można zapisać banku quizu: " + ex.getMessage());
            return false;
        }
    }

    private void start(String filter, int count) {
        if (phase != null) throw new IllegalArgumentException("Quiz już trwa.");
        if (count < 1 || count > 5) throw new IllegalArgumentException("Wybierz od 1 do 5 rund.");
        world = Bukkit.getWorld(EventWorld.NAME);
        if (world == null) throw new IllegalArgumentException("Świat eventowy jest wyłączony.");
        var selected = new ArrayList<>(bank.stream().filter(q -> filter.isEmpty() || q.category.equals(filter)).toList());
        if (selected.size() < count * 2) throw new IllegalArgumentException("Potrzeba co najmniej dwóch pytań na rundę.");
        java.util.Collections.shuffle(selected);
        rounds = count;
        perRound = Math.min(20, selected.size() / rounds);
        answerSeconds = Math.clamp(plugin.getConfig().getInt("quiz.answer-seconds", 20), 8, 90);
        session = List.copyOf(selected.subList(0, perRound * rounds));
        index = 0;
        run = System.currentTimeMillis();
        buildArena();
        set(Phase.SIGNUP, 60);
        Bukkit.broadcastMessage("Quiz Prawda/Fałsz • " + rounds + " rund, zapisy przez minutę. /event quiz join");
    }

    private void join(Player player) {
        UUID id = player.getUniqueId();
        if (!accepting()) { player.sendMessage("Zapisy do quizu są zamknięte."); return; }
        if (busy(id) || plugin.isPvpBusy(id) || plugin.isClockBusy(id) || plugin.isParkourBusy(id)) return;
        Entry entry = new Entry(player);
        player.closeInventory();
        if (!player.teleport(center())) return;
        players.put(id, entry);
        player.setCollidable(false);
        player.sendMessage("Wybierz zielone pole PRAWDA albo czerwone FAŁSZ, gdy pojawi się pytanie.");
    }

    boolean leave(Player player) {
        Entry entry = players.remove(player.getUniqueId());
        if (entry == null) return false;
        for (Player other : Bukkit.getOnlinePlayers()) {
            other.showPlayer(plugin, player);
            player.showPlayer(plugin, other);
        }
        player.setCollidable(entry.collidable);
        player.teleport(entry.previous);
        return true;
    }

    private void set(Phase next, int seconds) {
        phase = next;
        deadline = System.currentTimeMillis() + seconds * 1000L;
    }

    private void tick() {
        if (phase == null) return;
        long remaining = deadline - System.currentTimeMillis();
        if (remaining > 0) {
            long seconds = (remaining + 999) / 1000;
            if (phase == Phase.QUESTION && shownSeconds != seconds) {
                shownSeconds = seconds;
                for (Player player : online())
                    player.sendActionBar(Component.text("Quiz · " + seconds + " s na odpowiedź"));
            }
            return;
        }
        if (players.isEmpty()) { stop(false); return; }
        switch (phase) {
            case SIGNUP, PAUSE -> question();
            case QUESTION -> reveal();
            case REVEAL -> drop();
            case DROP -> advance();
        }
    }

    private void question() {
        Question q = session.get(index);
        if (index % perRound == 0) {
            restoreFloor();
            players.values().forEach(entry -> entry.alive = true);
        }
        set(Phase.QUESTION, answerSeconds);
        shownSeconds = -1;
        List<Player> present = online();
        for (Player player : present) {
            Entry entry = players.get(player.getUniqueId());
            entry.choice = null;
            relocate(player, entry.alive ? center() : balcony());
            player.sendMessage("Runda " + (index / perRound + 1) + "/" + rounds + " • [" + q.category + " / " + q.difficulty + "] "
                + q.text + " • " + answerSeconds + " s");
            if (!entry.alive) player.sendMessage(Component.text("Widownia: ")
                .append(Component.text("[PRAWDA]").clickEvent(ClickEvent.runCommand("/event quiz true")))
                .append(Component.text(" "))
                .append(Component.text("[FAŁSZ]").clickEvent(ClickEvent.runCommand("/event quiz false"))));
            for (Player other : present) if (player != other) player.hidePlayer(plugin, other);
        }
    }

    private void answer(Player player, boolean value) {
        Entry entry = players.get(player.getUniqueId());
        if (phase == Phase.QUESTION && System.currentTimeMillis() < deadline && entry != null && !entry.alive) {
            entry.choice = value;
            player.sendMessage(value ? "Wybrano PRAWDA." : "Wybrano FAŁSZ.");
        }
    }

    private void reveal() {
        Question q = session.get(index);
        set(Phase.REVEAL, 2);
        for (Player player : online()) {
            Entry entry = players.get(player.getUniqueId());
            if (entry.alive) {
                Location position = player.getLocation();
                int dx = position.getBlockX() - X;
                boolean overFloor = position.getBlockZ() >= Z - 5 && position.getBlockZ() <= Z + 6
                    && position.getBlockY() >= Y + 1 && position.getBlockY() <= Y + 3;
                entry.choice = !overFloor ? null : dx <= -2 ? Boolean.TRUE : dx >= 2 ? Boolean.FALSE : null;
            }
            if (entry.choice != null) {
                entry.participated = true;
                if (entry.choice == q.answer) {
                    if (entry.alive) entry.points++;
                    else entry.bonus += 5;
                }
            }
            player.sendMessage("Odpowiedź: " + (q.answer ? "PRAWDA" : "FAŁSZ"));
            for (Player other : Bukkit.getOnlinePlayers()) player.showPlayer(plugin, other);
        }
    }

    private void drop() {
        boolean answer = session.get(index).answer;
        set(Phase.DROP, 3);
        for (Player player : online()) {
            Entry entry = players.get(player.getUniqueId());
            if (!entry.alive || Boolean.valueOf(answer).equals(entry.choice)) continue;
            entry.alive = false;
            if (entry.choice == null) relocate(player, new Location(world, X + (answer ? 4.5 : -3.5), Y + 1, Z + 3.5));
        }
        side(!answer, Material.AIR);
    }

    private void advance() {
        for (Player player : online()) {
            if (!players.get(player.getUniqueId()).alive) relocate(player, balcony());
        }
        restoreFloor();
        if (++index >= session.size()) stop(true);
        else set(Phase.PAUSE, index % perRound == 0 ? 8 : 3);
    }

    void stop(boolean rewards) {
        if (phase == null) return;
        phase = null;
        restoreFloor();
        List<Player> order = online().stream()
            .filter(player -> players.get(player.getUniqueId()).participated)
            .sorted(Comparator.comparingInt((Player player) -> players.get(player.getUniqueId()).points).reversed()).toList();
        if (rewards) {
            int rank = 0, lastScore = -1;
            for (int i = 0; i < order.size(); i++) {
                Player player = order.get(i);
                Entry entry = players.get(player.getUniqueId());
                if (entry.points != lastScore) rank = i + 1;
                lastScore = entry.points;
                long payout = 75 + entry.bonus + (rank <= PLACE.length && entry.points > 0 ? PLACE[rank - 1] : 0);
                if (Bukkit.getPluginManager().isPluginEnabled("KrzywyCoins"))
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "krzywycoins:monety nagroda "
                        + player.getUniqueId() + " " + payout + " quiz-" + run);
                leave(player);
                if (entry.points > 0) givePlaceReward(player, rank);
                player.sendMessage("Quiz • miejsce " + rank + " · " + entry.points + " pkt · premia widowni " + entry.bonus + " monet.");
            }
        }
        for (Player player : online()) leave(player);
        players.clear();
    }

    private void givePlaceReward(Player player, int rank) {
        if (rank == 1 || rank == 2) {
            var book = new org.bukkit.inventory.ItemStack(Material.ENCHANTED_BOOK);
            var meta = (org.bukkit.inventory.meta.EnchantmentStorageMeta) book.getItemMeta();
            meta.addStoredEnchant(rank == 1 ? org.bukkit.enchantments.Enchantment.MENDING
                : org.bukkit.enchantments.Enchantment.UNBREAKING, rank == 1 ? 1 : 3, false);
            book.setItemMeta(meta);
            for (var extra : player.getInventory().addItem(book).values())
                player.getWorld().dropItem(player.getLocation(), extra, drop -> drop.setOwner(player.getUniqueId()));
        }
        if (rank == 1 && Bukkit.getPluginManager().isPluginEnabled("KrzywyItems")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(),
                "krzywyitems:krzywyitems hat " + player.getName() + " random");
        }
        if (rank <= 5 && Bukkit.getPluginManager().isPluginEnabled("KrzywyLootboxes")) {
            String type = rank == 1 ? "legendarna" : rank <= 3 ? "epicka" : "lepsza";
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "krzywylootboxes:lootbox give " + player.getName() + " " + type);
        }
    }

    private List<Player> online() {
        return players.keySet().stream().map(Bukkit::getPlayer).filter(java.util.Objects::nonNull).toList();
    }

    private void relocate(Player player, Location destination) {
        moving = true;
        try { player.teleport(destination); } finally { moving = false; }
    }

    @EventHandler public void quit(PlayerQuitEvent event) { leave(event.getPlayer()); }

    @EventHandler public void rejoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld().getName().equals(EventWorld.NAME) && Math.abs(player.getLocation().getBlockX() - X) <= 10
            && player.getLocation().getBlockZ() >= -9 && player.getLocation().getBlockZ() <= 16) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && !busy(player.getUniqueId())) player.teleport(EventWorld.lobby(player.getWorld()));
            });
        }
    }

    @EventHandler(ignoreCancelled = true) public void teleport(PlayerTeleportEvent event) {
        if (!moving && busy(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler public void move(PlayerMoveEvent event) {
        Entry entry = players.get(event.getPlayer().getUniqueId());
        Location to = event.getTo();
        if (entry == null || to == null || to.getWorld() != world) return;
        if (phase == Phase.REVEAL && entry.alive && event.getFrom().distanceSquared(to) > .0001) {
            event.setCancelled(true);
        } else if (to.getY() < Y - 12) {
            relocate(event.getPlayer(), entry.alive ? center() : balcony());
        } else if (Math.abs(to.getBlockX() - X) > 8 || to.getBlockZ() < -6 || to.getBlockZ() > 14
            || (!entry.alive && phase != Phase.DROP && to.getBlockZ() < 9)) {
            event.setCancelled(true);
        }
    }

    private Location center() { return new Location(world, X + .5, Y + 1, Z + .5, 0, 0); }
    private Location balcony() { return new Location(world, X + .5, Y + 4, Z + 11.5, 180, 15); }

    private void buildArena() {
        EventWorld.fill(world, X - 1, Y, Z - 5, X + 1, Y, Z + 6, Material.POLISHED_DEEPSLATE);
        EventWorld.fill(world, X - 8, Y + 3, Z + 9, X + 8, Y + 3, Z + 14, Material.QUARTZ_BRICKS);
        EventWorld.fill(world, X - 8, Y + 4, Z + 9, X + 8, Y + 5, Z + 9, Material.GLASS);
        restoreFloor();
        EventWorld.signAt(world, X - 5, Y + 1, Z - 4, "PRAWDA", "Lewe pole");
        EventWorld.signAt(world, X + 5, Y + 1, Z - 4, "FAŁSZ", "Prawe pole");
    }

    private void restoreFloor() {
        side(true, Material.LIME_CONCRETE);
        side(false, Material.RED_CONCRETE);
    }

    private void side(boolean answer, Material material) {
        EventWorld.fill(world, X + (answer ? -8 : 2), Y, Z - 5, X + (answer ? -2 : 8), Y, Z + 6, material);
    }
}
