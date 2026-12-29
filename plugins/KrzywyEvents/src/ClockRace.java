package pl.krzywy.events;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;

final class ClockRace implements Listener {
    private static final int FLOOR = EventWorld.FLOOR;
    private static final int TOTAL = 12;
    private static final int ORIGIN = 512;
    private static final int START_Z = 0;
    private static final int END_Z = 65;
    private static final int RACE_SECONDS = 14 * 60;
    private static final String[] TEAMS = {"Miedź", "Szron"};
    private record Runner(int team, Location previous) {}
    private record Point(int x, int z) {}

    private final KrzywyEvents plugin;
    private final Map<UUID, Runner> runners = new LinkedHashMap<>();
    private final Map<UUID, Integer> contributions = new HashMap<>();
    private final boolean[][] lit = new boolean[2][TOTAL];
    private final int[] points = new int[2];
    private World world;
    private BossBar bar;
    private long runId;
    private long starts;
    private long ends;
    private boolean running;

    ClockRace(KrzywyEvents plugin) { this.plugin = plugin; }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    boolean isBusy(UUID id) { return runners.containsKey(id); }
    boolean isOpen() { return bar != null; }
    boolean isAcceptingPlayers() { return isOpen() && !running && System.currentTimeMillis() < starts; }

    String status() {
        if (!isOpen()) return "Żaden event nie trwa.";
        if (!running) return "Wyścig Zegara • zapisy: " + runners.size() + " • /event join";
        return "Wyścig Zegara • Miedź " + points[0] + ":" + points[1] + " Szron.";
    }

    void start() {
        if (isOpen()) throw new IllegalArgumentException("Wyścig Zegara już trwa.");
        world = Bukkit.getWorld(EventWorld.NAME);
        if (world == null) throw new IllegalArgumentException("Do wyścigu potrzebny jest świat eventowy.");
        prepareWorld();
        runId = System.currentTimeMillis();
        starts = runId + 120_000L;
        ends = starts + RACE_SECONDS * 1000L;
        running = false;
        contributions.clear();
        java.util.Arrays.fill(points, 0);
        for (boolean[] team : lit) java.util.Arrays.fill(team, false);
        bar = Bukkit.createBossBar("Wyścig Zegara · zapisy", BarColor.YELLOW, BarStyle.SOLID);
        Bukkit.broadcastMessage("Wyścig Zegara • Zapisy przez 2 minuty! Dołącz do drużyny przez /event join.");
    }

    void join(Player player) {
        UUID id = player.getUniqueId();
        if (!isAcceptingPlayers()) {
            player.sendMessage("Zapisy do Wyścigu Zegara są zamknięte.");
            return;
        }
        if (runners.containsKey(id)) {
            player.sendMessage("Już czekasz na start. /event leave — wyjdź.");
            return;
        }
        if (plugin.isPvpBusy(id) || plugin.isParkourBusy(id) || plugin.isClockBusy(id)) {
            player.sendMessage("Najpierw opuść inną rozgrywkę.");
            return;
        }
        long copper = runners.values().stream().filter(r -> r.team == 0).count();
        int team = copper <= runners.size() - copper ? 0 : 1;
        Location before = player.getLocation();
        player.closeInventory();
        if (!player.teleport(spawn(team))) return;
        runners.put(id, new Runner(team, before));
        bar.addPlayer(player);
        player.sendMessage("Drużyna " + TEAMS[team] + " • po starcie klikaj lampy bieżącego etapu.");
    }

    boolean leave(Player player) {
        UUID id = player.getUniqueId();
        Runner runner = runners.remove(id);
        if (runner == null) return false;
        contributions.remove(id);
        if (bar != null) bar.removePlayer(player);
        player.teleport(runner.previous);
        return true;
    }

    void stop() { end(-1, false); }

    private void tick() {
        if (!isOpen()) return;
        long now = System.currentTimeMillis();
        if (!running && now >= starts) {
            balanceTeams();
            if (runners.values().stream().map(Runner::team).distinct().count() < 2) {
                Bukkit.broadcastMessage("Wyścig Zegara odwołany • potrzeba co najmniej po graczu w obu drużynach.");
                stop();
                return;
            }
            running = true;
            ends = now + RACE_SECONDS * 1000L;
            Bukkit.broadcastMessage("Wyścig Zegara wystartował! Odpalcie po cztery lampy w każdym z trzech sektorów.");
        }
        if (running && now >= ends) {
            end(points[0] == points[1] ? -1 : points[0] > points[1] ? 0 : 1, true);
            return;
        }
        long left = Math.max(0, ((running ? ends : starts) - now + 999) / 1000);
        bar.setTitle(running ? "Miedź " + points[0] + " : " + points[1] + " Szron  ·  " + left / 60 + ":" + String.format("%02d", left % 60)
            : "Wyścig Zegara · start za " + left + " s");
        bar.setProgress(Math.min(1, left / (double) (running ? RACE_SECONDS : 120)));
    }

    private void balanceTeams() {
        long copper = runners.values().stream().filter(r -> r.team == 0).count();
        long frost = runners.size() - copper;
        int crowded = copper > frost ? 0 : 1;
        long toMove = Math.abs(copper - frost) / 2;
        for (var entry : new ArrayList<>(runners.entrySet()).reversed()) {
            if (toMove == 0) break;
            Runner runner = entry.getValue();
            Player player = Bukkit.getPlayer(entry.getKey());
            if (runner.team != crowded || player == null) continue;
            int destination = 1 - crowded;
            runners.put(entry.getKey(), new Runner(destination, runner.previous));
            if (player.teleport(spawn(destination))) {
                player.sendMessage("Wyrównano drużyny. Teraz grasz dla: " + TEAMS[destination] + ".");
                toMove--;
            } else runners.put(entry.getKey(), runner);
        }
    }

    private void end(int winner, boolean competed) {
        if (!isOpen()) return;
        if (competed) {
            Bukkit.broadcastMessage(winner < 0 ? "Wyścig Zegara • remis " + points[0] + ":" + points[1] + "."
                : "Wyścig Zegara • wygrywa " + TEAMS[winner] + " (" + points[0] + ":" + points[1] + ")!");
        }
        bar.removeAll();
        bar = null;
        running = false;
        for (var entry : new ArrayList<>(runners.entrySet())) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) continue;
            Runner runner = entry.getValue();
            boolean contributed = contributions.getOrDefault(entry.getKey(), 0) > 0;
            leave(player);
            if (competed && contributed && Bukkit.getPluginManager().isPluginEnabled("KrzywyCoins")) {
                int reward = runner.team == winner ? 100 : 40;
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "krzywycoins:monety nagroda "
                    + player.getUniqueId() + " " + reward + " zegar-" + runId);
            }
        }
        runners.clear();
        contributions.clear();
    }

    @EventHandler public void click(PlayerInteractEvent event) {
        Runner runner = runners.get(event.getPlayer().getUniqueId());
        var block = event.getClickedBlock();
        if (runner == null) return;
        event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
        if (block == null || block.getWorld() != world || event.getHand() != EquipmentSlot.HAND
            || event.getAction() != Action.RIGHT_CLICK_BLOCK || block.getY() != FLOOR + 1
            || block.getType() != Material.REDSTONE_LAMP) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!running) { player.sendMessage("Poczekaj na wspólny start."); return; }
        if (System.currentTimeMillis() >= ends) return;
        List<Point> targets = stations(runner.team);
        int target = targets.indexOf(new Point(block.getX(), block.getZ()));
        if (target < 0 || lit[runner.team][target]) return;
        int phase = points[runner.team] / 4;
        if (target / 4 != phase) {
            player.sendMessage("Najpierw uruchom wszystkie lampy sektora " + (phase + 1) + ".");
            return;
        }
        lit[runner.team][target] = true;
        block.setType(Material.SEA_LANTERN, false);
        contributions.merge(player.getUniqueId(), 1, Integer::sum);
        int score = ++points[runner.team];
        if (score == TOTAL) {
            end(runner.team, true);
        } else if (score % 4 == 0) {
            for (var entry : runners.entrySet()) {
                Player online = Bukkit.getPlayer(entry.getKey());
                if (online != null && entry.getValue().team == runner.team)
                    online.sendTitle("Sektor " + (phase + 2), "Drużyna " + TEAMS[runner.team] + " · " + score + "/12", 5, 35, 10);
            }
        } else {
            player.sendActionBar("Lampa uruchomiona · " + score + "/12");
        }
    }

    @EventHandler public void move(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        Runner runner = runners.get(event.getPlayer().getUniqueId());
        if (runner == null || event.getTo().getWorld() != world) return;
        Location to = event.getTo();
        if (!running && to.getBlockZ() > 5) { event.setCancelled(true); return; }
        if (!inside(to, runner.team)) event.setTo(spawn(runner.team));
    }

    @EventHandler(ignoreCancelled = true) public void teleport(org.bukkit.event.player.PlayerTeleportEvent event) {
        Runner runner = runners.get(event.getPlayer().getUniqueId());
        Location target = event.getTo();
        if (runner != null && (target == null || target.getWorld() != world || !inside(target, runner.team)
            || !running && target.getBlockZ() > 5)) event.setCancelled(true);
    }

    @EventHandler public void quit(PlayerQuitEvent event) { leave(event.getPlayer()); }

    @EventHandler public void joinRecovery(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Location location = player.getLocation();
        if (!location.getWorld().getName().equals(EventWorld.NAME)
            || (!inside(location, 0) && !inside(location, 1))) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && !isBusy(player.getUniqueId()))
                player.teleport(EventWorld.lobby(location.getWorld()));
        });
    }

    private boolean inside(Location location, int team) {
        return Math.abs(location.getBlockX() - center(team)) <= 10
            && location.getBlockZ() >= START_Z && location.getBlockZ() <= END_Z
            && location.getBlockY() >= FLOOR - 2 && location.getBlockY() <= FLOOR + 7;
    }

    private int center(int team) { return ORIGIN + team * 42; }

    private Location spawn(int team) { return new Location(world, center(team) + .5, FLOOR + 1, 2.5, 0, 0); }

    private List<Point> stations(int team) {
        int x = center(team);
        return List.of(
            new Point(x - 7, 9), new Point(x + 7, 11), new Point(x - 5, 17), new Point(x + 5, 17),
            new Point(x - 7, 24), new Point(x + 7, 27), new Point(x - 6, 34), new Point(x + 6, 35),
            new Point(x - 7, 43), new Point(x + 7, 46), new Point(x - 5, 55), new Point(x + 5, 57));
    }

    private void prepareWorld() {
        NamespacedKey key = new NamespacedKey(plugin, "clock_race_layout");
        boolean existing = world.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
        for (int team = 0; team < 2; team++) {
            int x = center(team);
            Material trim = team == 0 ? Material.CUT_COPPER : Material.PACKED_ICE;
            if (!existing) {
                EventWorld.fill(world, x - 10, FLOOR, START_Z, x + 10, FLOOR, END_Z, Material.POLISHED_DEEPSLATE);
                for (int side : new int[]{-10, 10})
                    EventWorld.fill(world, x + side, FLOOR + 1, START_Z, x + side, FLOOR + 4, END_Z, trim);
                for (int z : new int[]{START_Z, END_Z})
                    EventWorld.fill(world, x - 10, FLOOR + 1, z, x + 10, FLOOR + 4, z, trim);
                for (int z : new int[]{5, 20, 39}) {
                    EventWorld.fill(world, x - 9, FLOOR, z, x + 9, FLOOR, z, trim);
                    EventWorld.fill(world, x - 9, FLOOR + 1, z, x - 3, FLOOR + 3, z, trim);
                    EventWorld.fill(world, x + 3, FLOOR + 1, z, x + 9, FLOOR + 3, z, trim);
                }
                for (int z : new int[]{13, 30, 51}) {
                    EventWorld.fill(world, x - 2, FLOOR + 1, z, x + 2, FLOOR + 2, z, Material.TUFF_BRICKS);
                    EventWorld.set(world, x, FLOOR + 3, z, Material.SEA_LANTERN);
                    for (int dx : new int[]{-8, 8}) {
                        EventWorld.set(world, x + dx, FLOOR, z, Material.SEA_LANTERN);
                        EventWorld.set(world, x + dx, FLOOR, z + 4, Material.SEA_LANTERN);
                    }
                }
            }
            for (Point point : stations(team)) EventWorld.set(world, point.x, FLOOR + 1, point.z, Material.REDSTONE_LAMP);
        }
        if (!existing) {
            world.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            world.save();
        }
    }
}
