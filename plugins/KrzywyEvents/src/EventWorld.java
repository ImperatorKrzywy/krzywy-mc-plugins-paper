package pl.krzywy.events;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.sign.Side;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.persistence.PersistentDataType;
import net.kyori.adventure.text.Component;

final class EventWorld {
    static final String NAME = "krzywy_eventy";
    static final int FLOOR = 80;
    private static final int LAYOUT_VERSION = 2;

    record Arena(String name, int center, List<Location> spawns) {}

    private record Theme(String name, int center, Material floor, Material trim, Material walls) {}

    private static final List<Theme> THEMES = List.of(
        new Theme("Twierdza Bazaltowa", 128, Material.POLISHED_BLACKSTONE_BRICKS, Material.CRIMSON_PLANKS, Material.POLISHED_BASALT),
        new Theme("Zatopiony Dziedziniec", 256, Material.PRISMARINE_BRICKS, Material.DARK_PRISMARINE, Material.CYAN_STAINED_GLASS),
        new Theme("Ruiny na Wydmach", 384, Material.SMOOTH_SANDSTONE, Material.CUT_RED_SANDSTONE, Material.CHISELED_SANDSTONE)
    );

    static World open(KrzywyEvents plugin) {
        World world = Bukkit.getWorld(NAME);
        if (world == null) {
            world = Bukkit.createWorld(new WorldCreator(NAME)
                .generator(new ChunkGenerator() {
                    @Override public Location getFixedSpawnLocation(World generated, Random random) {
                        return lobby(generated);
                    }
                })
                .generateStructures(false));
        }
        if (world == null) throw new IllegalStateException("Nie udało się otworzyć świata eventów.");
        world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        world.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        world.setGameRule(GameRule.MOB_GRIEFING, false);
        world.setTime(6000);
        world.setSpawnLocation(0, FLOOR + 1, 0);
        var key = new NamespacedKey(plugin, "event_layout");
        var data = world.getPersistentDataContainer();
        if (!Integer.valueOf(LAYOUT_VERSION).equals(data.get(key, PersistentDataType.INTEGER))) {
            Integer previous = data.get(key, PersistentDataType.INTEGER);
            if (previous == null || previous < 1) {
                buildLobby(world);
                for (Theme theme : THEMES) buildArena(world, theme);
            }
            buildMonument(world);
            for (Theme theme : THEMES) buildGallery(world, theme);
            MazeEvent.build(world);
            data.set(key, PersistentDataType.INTEGER, LAYOUT_VERSION);
            world.save();
        }
        return world;
    }

    static Location lobby(World world) {
        return new Location(world, 0.5, FLOOR + 1, 9.5, 180, 0);
    }

    static List<Arena> arenas(World world) {
        return THEMES.stream().map(theme -> {
            List<Location> spawns = new ArrayList<>();
            for (int offset : new int[]{0, -8, 8, -14}) {
                spawns.add(new Location(world, theme.center() - 15.5, FLOOR + 1, offset + 0.5, -90, 0));
                spawns.add(new Location(world, theme.center() + 16.5, FLOOR + 1, -offset + 0.5, 90, 0));
            }
            return new Arena(theme.name(), theme.center(), List.copyOf(spawns));
        }).toList();
    }

    private static void buildLobby(World world) {
        court(world, 0, 15, 4, Material.POLISHED_DEEPSLATE, Material.SMOOTH_QUARTZ, Material.RED_NETHER_BRICKS);
        for (int x : new int[]{-8, 0, 8}) {
            fill(world, x - 2, FLOOR, -11, x + 2, FLOOR, -5, Material.RED_WOOL);
            fill(world, x - 2, FLOOR + 1, -11, x - 2, FLOOR + 5, -11, Material.QUARTZ_PILLAR);
            fill(world, x + 2, FLOOR + 1, -11, x + 2, FLOOR + 5, -11, Material.QUARTZ_PILLAR);
            fill(world, x - 2, FLOOR + 5, -11, x + 2, FLOOR + 5, -11, Material.RED_NETHER_BRICKS);
            set(world, x, FLOOR + 4, -11, Material.SEA_LANTERN);
        }
        sign(world, -8, "ARENA PvP", "1v1 · FFA · team");
        sign(world, 0, "PARKOUR DNIA", "Kliknij, aby wejść");
        sign(world, 8, "POWRÓT", "Kliknij, aby wyjść");
    }

    private static void sign(World world, int x, String title, String action) {
        signAt(world, x, FLOOR + 1, -11, title, action);
    }

    static void signAt(World world, int x, int y, int z, String title, String action) {
        set(world, x, y, z, Material.SPRUCE_SIGN);
        var block = world.getBlockAt(x, y, z);
        var facing = (Rotatable) block.getBlockData();
        facing.setRotation(BlockFace.SOUTH);
        block.setBlockData(facing, false);
        if (block.getState() instanceof Sign sign) {
            sign.getSide(Side.FRONT).line(1, Component.text(title));
            sign.getSide(Side.FRONT).line(2, Component.text(action));
            sign.setWaxed(true);
            sign.update();
        }
    }

    private static void buildMonument(World world) {
        fill(world, 9, FLOOR, 2, 13, FLOOR, 7, Material.GILDED_BLACKSTONE);
        fill(world, 10, FLOOR + 1, 3, 12, FLOOR + 1, 5, Material.POLISHED_BLACKSTONE_BRICKS);
        set(world, 11, FLOOR + 2, 4, Material.ENDER_CHEST);
        signAt(world, 11, FLOOR + 1, 6, "LOOTBOXY", "Otwórz schowek");
        signAt(world, -11, FLOOR + 1, 6, "LABIRYNT", "1, 2 lub 3");
        signAt(world, -11, FLOOR + 1, -2, "WIDOWNIA", "Oglądaj PvP");
    }

    private static void buildGallery(World world, Theme theme) {
        int x = theme.center();
        int deck = FLOOR + 8;
        fill(world, x - 18, deck, -27, x + 18, deck, -20, theme.walls());
        fill(world, x - 17, deck + 1, -26, x + 17, deck + 1, -26, theme.trim());
        fill(world, x - 18, deck + 1, -20, x + 18, deck + 4, -20, Material.GLASS);
        fill(world, x - 18, deck + 1, -27, x + 18, deck + 2, -27, Material.GLASS);
        for (int dx : new int[]{-18, 18}) {
            fill(world, x + dx, deck + 1, -27, x + dx, deck + 2, -20, Material.GLASS);
            fill(world, x + dx, FLOOR - 2, -25, x + dx, deck, -25, theme.walls());
            fill(world, x + dx, FLOOR, 21, x + dx, FLOOR + 11, 23, theme.trim());
            set(world, x + dx, FLOOR + 12, 22, Material.SEA_LANTERN);
        }
        for (int dx = -15; dx <= 15; dx += 5) set(world, x + dx, deck, -22, Material.SEA_LANTERN);
    }

    private static void buildArena(World world, Theme theme) {
        int x = theme.center();
        court(world, x, 20, 6, theme.floor(), theme.trim(), theme.walls());
        switch (x) {
            case 128 -> {
                fill(world, x - 3, FLOOR + 1, -3, x + 3, FLOOR + 3, 3, theme.walls());
                for (int side : new int[]{-10, 10}) {
                    fill(world, x - 6, FLOOR + 1, side, x - 2, FLOOR + 2, side, theme.trim());
                    fill(world, x + 2, FLOOR + 1, side, x + 6, FLOOR + 2, side, theme.trim());
                }
            }
            case 256 -> {
                for (int dx : new int[]{-7, 7}) {
                    for (int z : new int[]{-7, 7}) {
                        fill(world, x + dx - 1, FLOOR + 1, z - 1, x + dx + 1, FLOOR + 4, z + 1, theme.trim());
                        set(world, x + dx, FLOOR + 5, z, Material.SEA_LANTERN);
                    }
                }
                fill(world, x - 2, FLOOR, -2, x + 2, FLOOR, 2, Material.SEA_LANTERN);
            }
            case 384 -> {
                for (int side : new int[]{-1, 1}) {
                    int z = side * 9;
                    fill(world, x - 8, FLOOR + 1, z, x + 8, FLOOR + 2, z, theme.walls());
                    fill(world, x - 2, FLOOR + 1, Math.min(z, z - side * 4),
                        x + 2, FLOOR + 1, Math.max(z, z - side * 4), theme.trim());
                }
                fill(world, x - 2, FLOOR + 1, -2, x + 2, FLOOR + 1, 2, theme.trim());
            }
        }
    }

    private static void court(World world, int x, int radius, int wallHeight,
                              Material floor, Material trim, Material walls) {
        fill(world, x - radius, FLOOR, -radius, x + radius, FLOOR, radius, floor);
        for (int edge : new int[]{-radius, radius}) {
            fill(world, x + edge, FLOOR + 1, -radius, x + edge, FLOOR + wallHeight, radius, walls);
            fill(world, x - radius, FLOOR + 1, edge, x + radius, FLOOR + wallHeight, edge, walls);
            fill(world, x + edge, FLOOR + wallHeight + 1, -radius, x + edge, FLOOR + wallHeight + 1, radius, trim);
            fill(world, x - radius, FLOOR + wallHeight + 1, edge, x + radius, FLOOR + wallHeight + 1, edge, trim);
        }
        for (int dx = -radius + 2; dx <= radius - 2; dx += 4) {
            for (int z = -radius + 2; z <= radius - 2; z += 4) {
                set(world, x + dx, FLOOR, z, Material.SEA_LANTERN);
            }
        }
    }

    static void fill(World world, int x1, int y1, int z1, int x2, int y2, int z2, Material material) {
        for (int x = x1; x <= x2; x++)
            for (int y = y1; y <= y2; y++)
                for (int z = z1; z <= z2; z++) set(world, x, y, z, material);
    }

    static void set(World world, int x, int y, int z, Material material) {
        world.getBlockAt(x, y, z).setType(material, false);
    }
}
