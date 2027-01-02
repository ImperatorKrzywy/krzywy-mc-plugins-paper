package pl.krzywy.events;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;

enum LobbyStation {
    PVP(-8, 1, -11, Material.SMITHING_TABLE, "Arena PvP", "1v1 · FFA · Drużyny"),
    PARKOUR(0, 1, -11, Material.SLIME_BLOCK, "Parkour dnia", "Wskocz na trasę"),
    EXIT(8, 1, -11, Material.LODESTONE, "Powrót", "Wróć do Overworldu"),
    MAZE(-11, 1, 6, Material.CHISELED_STONE_BRICKS, "Labirynt", "Wylosuj trasę"),
    WATCH(-11, 1, -2, Material.TINTED_GLASS, "Widownia", "Zobacz arenę lub mecz"),
    HORDE(6, 1, 5, Material.BLAST_FURNACE, "Horda", "Zapisy · trening · widownia"),
    LOOTBOX(11, 2, 4, Material.ENDER_CHEST, "Lootboxy", "Otwórz schowek");

    private final int x, height, z;
    private final Material material;
    private final String title, subtitle;

    LobbyStation(int x, int height, int z, Material material, String title, String subtitle) {
        this.x = x;
        this.height = height;
        this.z = z;
        this.material = material;
        this.title = title;
        this.subtitle = subtitle;
    }

    static void install(World world) {
        Block oldLootboxSign = world.getBlockAt(11, EventWorld.FLOOR + 1, 6);
        if (oldLootboxSign.getType() == Material.SPRUCE_SIGN) oldLootboxSign.setType(Material.AIR, false);
        for (LobbyStation station : values()) {
            int y = EventWorld.FLOOR + station.height;
            if (station != LOOTBOX) EventWorld.set(world, station.x, y - 1, station.z, Material.GILDED_BLACKSTONE);
            EventWorld.set(world, station.x, y, station.z, station.material);
            Location label = new Location(world, station.x + 0.5, y + 1.45, station.z + 0.5);
            String tag = "krzywy_lobby_" + station.name();
            for (TextDisplay display : world.getNearbyEntitiesByType(TextDisplay.class, label, 1.0))
                if (display.getScoreboardTags().contains(tag)) display.remove();
            world.spawn(label, TextDisplay.class, display -> {
                display.addScoreboardTag(tag);
                display.setBillboard(Display.Billboard.CENTER);
                display.setShadowed(true);
                display.text(Component.text(station.title, NamedTextColor.GOLD)
                    .append(Component.newline()).append(Component.text(station.subtitle, NamedTextColor.WHITE)));
            });
        }
    }

    static LobbyStation matching(Block block) {
        for (LobbyStation station : values()) {
            if (block.getX() == station.x && block.getY() == EventWorld.FLOOR + station.height
                && block.getZ() == station.z && block.getType() == station.material) return station;
        }
        return null;
    }
}
