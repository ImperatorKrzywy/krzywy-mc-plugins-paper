package pl.krzywy.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

final class MazeEvent {
    private static final int SIZE = 11;
    private static final int FLOOR = EventWorld.FLOOR;
    private static final int Z = 110;
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DZ = {0, 1, 0, -1};
    private static final int[] EXIT = {1, 5, 9};
    private static final Material[] MARKERS = {Material.RED_GLAZED_TERRACOTTA, Material.CYAN_GLAZED_TERRACOTTA, Material.YELLOW_GLAZED_TERRACOTTA};
    private static final Material[] WALLS = {Material.MOSSY_STONE_BRICKS, Material.PACKED_ICE, Material.CUT_SANDSTONE};
    private static final int[][] RANK = {{0, 2, 1}, {2, 1, 0}, {1, 0, 2}};
    private static final String[] NAMES = {"Kamienne Krypty", "Lodowe Korytarze", "Piaskowe Podziemia"};
    private static final String[] TIERS = {"brązowa", "srebrna", "złota"};
    private static final int[] REWARDS = {20, 45, 80};

    static void build(World world) {
        for (int index = 0; index < NAMES.length; index++) {
            int x = origin(index);
            var open = new boolean[SIZE * 2 + 1][SIZE * 2 + 1];
            carve(open, new Random(932571L + index * 421L), 5, 0);
            EventWorld.fill(world, x, FLOOR, Z, x + 2 * SIZE, FLOOR, Z + 2 * SIZE, Material.SMOOTH_STONE);
            EventWorld.fill(world, x, FLOOR + 4, Z, x + 2 * SIZE, FLOOR + 4, Z + 2 * SIZE, Material.GLASS);
            for (int col = 0; col < open.length; col++) {
                for (int row = 0; row < open[col].length; row++) {
                    if (!open[col][row]) EventWorld.fill(world, x + col, FLOOR + 1, Z + row,
                        x + col, FLOOR + 3, Z + row, WALLS[index]);
                    else if ((col + row) % 4 == 2) EventWorld.set(world, x + col, FLOOR, Z + row, Material.SEA_LANTERN);
                }
            }
            for (int i = 0; i < EXIT.length; i++) {
                EventWorld.set(world, x + 2 * EXIT[i] + 1, FLOOR, Z + 2 * SIZE - 1, MARKERS[i]);
            }
        }
    }

    private static void carve(boolean[][] open, Random random, int x, int z) {
        open[2 * x + 1][2 * z + 1] = true;
        var directions = new ArrayList<>(java.util.List.of(0, 1, 2, 3));
        Collections.shuffle(directions, random);
        for (int d : directions) {
            int nx = x + DX[d], nz = z + DZ[d];
            if (nx < 0 || nx >= SIZE || nz < 0 || nz >= SIZE || open[2 * nx + 1][2 * nz + 1]) continue;
            open[x + nx + 1][z + nz + 1] = true;
            carve(open, random, nx, nz);
        }
    }

    static int origin(int index) { return index * 48; }

    static boolean inside(Location here) {
        if (here.getBlockZ() < Z || here.getBlockZ() > Z + SIZE * 2) return false;
        for (int i = 0; i < NAMES.length; i++)
            if (here.getBlockX() >= origin(i) && here.getBlockX() <= origin(i) + SIZE * 2) return true;
        return false;
    }

    static void enter(Player player, World world, int index) {
        if (player.teleport(new Location(world, origin(index) + 11.5, FLOOR + 1, Z + 1.5, 0, 0))) {
            player.sendMessage(NAMES[index] + " • Trzy finały czekają przy odległej ścianie. Kiedy trafisz w ślepy zaułek, wróć do ostatniego rozwidlenia.");
            player.sendMessage("Zwróć uwagę na światło pod nogami i na kolor tuż przed ścianą. /event lobby — powrót.");
        }
    }

    static void finish(Player player, Location at) {
        if (at.getBlockZ() != Z + 2 * SIZE - 1 || at.getBlockY() != FLOOR + 1) return;
        for (int maze = 0; maze < NAMES.length; maze++) {
            for (int i = 0; i < EXIT.length; i++) {
                if (at.getBlockX() != origin(maze) + 2 * EXIT[i] + 1) continue;
                int rank = RANK[maze][i];
                if (!Bukkit.getPluginManager().isPluginEnabled("KrzywyCoins")) {
                    player.sendMessage("Nagrody labiryntu chwilowo niedostępne.");
                    return;
                }
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "krzywycoins:monety nagroda "
                    + player.getUniqueId() + " " + REWARDS[rank] + " labirynt-" + (maze + 1) + "-" + rank);
                player.sendMessage("Meta • " + TIERS[rank] + " ranga. Pierwsze odkrycie jest warte " + REWARDS[rank] + " monet.");
                player.teleport(EventWorld.lobby(at.getWorld()));
                return;
            }
        }
    }
}
