package pl.krzywy.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

final class MazeEvent {
    private static final int FLOOR = EventWorld.FLOOR;
    private static final int Z = 110;
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DZ = {0, 1, 0, -1};
    private static final Material[] MARKERS = {Material.RED_GLAZED_TERRACOTTA, Material.CYAN_GLAZED_TERRACOTTA, Material.YELLOW_GLAZED_TERRACOTTA};
    private static final String[] TIERS = {"brązowa", "srebrna", "złota"};
    private static final int[] REWARDS = {20, 45, 80};

    private record Point(int x, int z) {}
    private record Maze(String name, int size, Material wall, Material floor, Material room,
                        List<Integer> ranks, List<Point> rooms) {
        List<Point> exits() {
            return List.of(new Point(1, size + 4), new Point(size, 2 * size - 1), new Point(2 * size - 1, size + 2));
        }
    }

    private static final List<Maze> MAZES = List.of(
        new Maze("Kamienne Krypty", 15, Material.MOSSY_STONE_BRICKS, Material.STONE_BRICKS,
            Material.POLISHED_DEEPSLATE, List.of(0, 2, 1), List.of(new Point(4, 4), new Point(10, 10))),
        new Maze("Lodowe Korytarze", 17, Material.PACKED_ICE, Material.POLISHED_DIORITE,
            Material.SNOW_BLOCK, List.of(2, 1, 0), List.of(new Point(4, 6), new Point(12, 6), new Point(8, 12))),
        new Maze("Piaskowe Podziemia", 19, Material.CUT_SANDSTONE, Material.SMOOTH_SANDSTONE,
            Material.CUT_RED_SANDSTONE, List.of(1, 0, 2), List.of(new Point(7, 5), new Point(5, 13), new Point(13, 13)))
    );

    static void build(World world) {
        for (int index = 0; index < MAZES.size(); index++) {
            Maze maze = MAZES.get(index);
            int x = origin(index), size = maze.size(), width = size * 2 + 1;
            var open = new boolean[width][width];
            var rooms = new boolean[width][width];
            Random random = new Random(932571L + index * 421L);
            carve(open, size, random, size / 2, 0);
            for (Point room : maze.rooms()) {
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++) {
                        int col = 2 * room.x() + 1 + dx, row = 2 * room.z() + 1 + dz;
                        open[col][row] = true;
                        rooms[col][row] = true;
                    }
            }
            int links = 5 + index * 4;
            for (int attempt = 0; attempt < 160 && links > 0; attempt++) {
                int col = 2 * (1 + random.nextInt(size - 1));
                int row = 2 * random.nextInt(size) + 1;
                if (random.nextBoolean()) {
                    int swap = col;
                    col = row;
                    row = swap;
                }
                if (!open[col][row]) {
                    open[col][row] = true;
                    links--;
                }
            }
            EventWorld.fill(world, x, FLOOR + 4, Z, x + width - 1, FLOOR + 4, Z + width - 1, Material.GLASS);
            for (int col = 0; col < width; col++) {
                for (int row = 0; row < width; row++) {
                    Material floor = rooms[col][row] ? maze.room() : maze.floor();
                    if (open[col][row] && (col + row) % 8 == 2) floor = Material.SEA_LANTERN;
                    EventWorld.set(world, x + col, FLOOR, Z + row, floor);
                    EventWorld.fill(world, x + col, FLOOR + 1, Z + row,
                        x + col, FLOOR + 3, Z + row, open[col][row] ? Material.AIR : maze.wall());
                }
            }
            List<Point> exits = maze.exits();
            for (int i = 0; i < exits.size(); i++) {
                Point exit = exits.get(i);
                EventWorld.set(world, x + exit.x(), FLOOR, Z + exit.z(), MARKERS[i]);
            }
        }
    }

    private static void carve(boolean[][] open, int size, Random random, int x, int z) {
        open[2 * x + 1][2 * z + 1] = true;
        var directions = new ArrayList<>(List.of(0, 1, 2, 3));
        Collections.shuffle(directions, random);
        for (int d : directions) {
            int nx = x + DX[d], nz = z + DZ[d];
            if (nx < 0 || nx >= size || nz < 0 || nz >= size || open[2 * nx + 1][2 * nz + 1]) continue;
            open[x + nx + 1][z + nz + 1] = true;
            carve(open, size, random, nx, nz);
        }
    }

    private static int origin(int index) { return index * 48; }

    private static int exitAt(Location here, int index) {
        if (here.getBlockY() != FLOOR + 1) return -1;
        Point local = new Point(here.getBlockX() - origin(index), here.getBlockZ() - Z);
        return MAZES.get(index).exits().indexOf(local);
    }

    static boolean isExit(Location here) {
        if (here.getBlockZ() < Z || here.getBlockZ() > Z + 38) return false;
        for (int i = 0; i < MAZES.size(); i++) if (exitAt(here, i) >= 0) return true;
        return false;
    }

    static void enter(Player player, World world, int index) {
        Maze maze = MAZES.get(index);
        if (player.teleport(new Location(world, origin(index) + maze.size() + 0.5, FLOOR + 1, Z + 1.5, 0, 0))) {
            player.sendMessage(maze.name() + " • Trzy oddzielne finały czekają przy różnych ścianach.");
            player.sendMessage("Zmieniona posadzka oznacza komnatę. Wykorzystaj ją jako punkt odniesienia, gdy korytarz zawraca. /event lobby — powrót.");
        }
    }

    static void finish(Player player, Location at) {
        for (int index = 0; index < MAZES.size(); index++) {
            int exit = exitAt(at, index);
            if (exit < 0) continue;
            if (!Bukkit.getPluginManager().isPluginEnabled("KrzywyCoins")) {
                player.sendMessage("Nagrody labiryntu chwilowo niedostępne.");
                return;
            }
            int rank = MAZES.get(index).ranks().get(exit);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "krzywycoins:monety nagroda "
                + player.getUniqueId() + " " + REWARDS[rank] + " labirynt-" + (index + 1) + "-" + rank);
            player.sendMessage("Meta • " + TIERS[rank] + " ranga. Pierwsze odkrycie jest warte " + REWARDS[rank] + " monet.");
            player.teleport(EventWorld.lobby(at.getWorld()));
            return;
        }
    }
}
