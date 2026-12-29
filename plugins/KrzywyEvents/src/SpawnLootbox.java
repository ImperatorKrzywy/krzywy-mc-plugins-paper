package pl.krzywy.events;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Rotatable;
import org.bukkit.entity.Player;

final class SpawnLootbox {
    private static final String PATH = "event-world.spawn-lootbox.";

    static Location prepare(KrzywyEvents plugin) {
        var cfg = plugin.getConfig();
        if (!cfg.getBoolean(PATH + "enabled", true)) return null;
        String saved = cfg.getString(PATH + "world", "");
        if (!saved.isBlank()) {
            World world = Bukkit.getWorld(saved);
            return world == null ? null : new Location(world, cfg.getInt(PATH + "x"),
                cfg.getInt(PATH + "y"), cfg.getInt(PATH + "z"));
        }
        World world = Bukkit.getWorlds().stream()
            .filter(candidate -> candidate.getEnvironment() == World.Environment.NORMAL)
            .filter(candidate -> !candidate.getName().equals(EventWorld.NAME))
            .filter(candidate -> !candidate.getName().equals(cfg.getString("pvp.arena.world", "arena_pvp")))
            .filter(candidate -> !candidate.getName().equals(cfg.getString("parkour.world", "krzywy_parkour")))
            .findFirst().orElse(null);
        if (world == null) return null;
        Location spawn = world.getSpawnLocation();
        for (int radius = 4; radius <= 28; radius += 2) {
            for (int dx = -radius; dx <= radius; dx += 2) {
                for (int dz = -radius; dz <= radius; dz += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int x = spawn.getBlockX() + dx;
                    int z = spawn.getBlockZ() + dz;
                    int y = spawn.getBlockY();
                    if (!clear(world, x, y, z)) continue;
                    Location anchor = new Location(world, x, y, z);
                    build(anchor, dz > 0);
                    cfg.set(PATH + "world", world.getName());
                    cfg.set(PATH + "x", x);
                    cfg.set(PATH + "y", y);
                    cfg.set(PATH + "z", z);
                    cfg.set(PATH + "north", dz > 0);
                    plugin.saveConfig();
                    plugin.getLogger().info("Monument lootboxów przy spawnie: " + x + " " + y + " " + z);
                    return anchor;
                }
            }
        }
        plugin.getLogger().warning("Brak wolnego, płaskiego miejsca przy spawnie na monument lootboxów.");
        return null;
    }

    private static boolean clear(World world, int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!world.getBlockAt(x + dx, y - 1, z + dz).getType().isSolid()) return false;
                for (int dy = 0; dy <= 2; dy++) {
                    if (!world.getBlockAt(x + dx, y + dy, z + dz).getType().isAir()) return false;
                }
            }
        }
        return true;
    }

    private static void build(Location base, boolean north) {
        World world = base.getWorld();
        int x = base.getBlockX(), y = base.getBlockY(), z = base.getBlockZ();
        EventWorld.fill(world, x - 1, y, z - 1, x + 1, y, z + 1, Material.GILDED_BLACKSTONE);
        EventWorld.set(world, x, y + 1, z, Material.POLISHED_BLACKSTONE_BRICKS);
        EventWorld.set(world, x, y + 2, z, Material.ENDER_CHEST);
        int signZ = z + (north ? -1 : 1);
        EventWorld.signAt(world, x, y + 1, signZ, "LOOTBOXY", "Otwórz schowek");
        if (north) {
            Block block = world.getBlockAt(x, y + 1, signZ);
            if (block.getBlockData() instanceof Rotatable data) {
                data.setRotation(BlockFace.NORTH);
                block.setBlockData(data, false);
            }
        }
    }

    static boolean matches(Block block, Location base, boolean north) {
        if (base == null || block.getWorld() != base.getWorld() || block.getX() != base.getBlockX()) return false;
        int dy = block.getY() - base.getBlockY(), dz = block.getZ() - base.getBlockZ();
        return dy == 2 && dz == 0 && block.getType() == Material.ENDER_CHEST
            || dy == 1 && dz == (north ? -1 : 1) && block.getType() == Material.SPRUCE_SIGN;
    }

    static void open(Player player) {
        if (Bukkit.getPluginManager().isPluginEnabled("KrzywyLootboxes"))
            player.performCommand("krzywylootboxes:lootbox storage");
        else player.sendMessage("Schowek lootboxów chwilowo niedostępny.");
    }
}
