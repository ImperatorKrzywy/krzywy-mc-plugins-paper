package pl.krzywy.events;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

final class HordeState {
    private final KrzywyEvents plugin;
    private final File file;
    private final NamespacedKey marker;
    private YamlConfiguration data;

    HordeState(KrzywyEvents plugin) {
        this.plugin = plugin;
        marker = new NamespacedKey(plugin, "horda_zapis");
        file = new File(plugin.getDataFolder(), "horda.yml");
        data = new YamlConfiguration();
        if (file.exists()) {
            try { data.load(file); }
            catch (Exception ex) {
                plugin.getLogger().severe("Nie można odczytać horda.yml: " + ex.getMessage());
                data = null;
            }
        }
    }

    YamlConfiguration data() { return data; }

    boolean save() {
        File temp = new File(file.getParentFile(), "horda.tmp");
        try {
            data.save(temp);
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException ex) {
            plugin.getLogger().severe("Zapis Hordy: " + ex.getMessage());
            return false;
        }
    }

    private String path(UUID id) { return "ekwipunki." + id; }

    boolean has(UUID id) { return data != null && data.isConfigurationSection(path(id)); }

    boolean capture(Player player) {
        UUID id = player.getUniqueId();
        if (data == null || has(id)) return false;
        String p = path(id);
        data.set(p + ".items", Arrays.asList(player.getInventory().getContents()));
        data.set(p + ".slot", player.getInventory().getHeldItemSlot());
        data.set(p + ".location", player.getLocation());
        data.set(p + ".mode", player.getGameMode().name());
        data.set(p + ".health", player.getHealth());
        data.set(p + ".food", player.getFoodLevel());
        data.set(p + ".saturation", player.getSaturation());
        data.set(p + ".exhaustion", player.getExhaustion());
        data.set(p + ".experience", player.calculateTotalExperiencePoints());
        data.set(p + ".effects", player.getActivePotionEffects().stream().toList());
        data.set(p + ".absorption", player.getAbsorptionAmount());
        data.set(p + ".allowFlight", player.getAllowFlight());
        data.set(p + ".flying", player.isFlying());
        data.set(p + ".invulnerable", player.isInvulnerable());
        if (save()) {
            player.getPersistentDataContainer().set(marker, PersistentDataType.BYTE, (byte) 1);
            return true;
        }
        data.set(p, null);
        return false;
    }

    boolean restore(Player player) {
        if (!has(player.getUniqueId())) {
            if (data != null) player.getPersistentDataContainer().remove(marker);
            return data != null;
        }
        if (player.isDead()) return false;
        String path = path(player.getUniqueId());
        var saved = data.getConfigurationSection(path);
        if (saved == null) return false;
        var location = saved.getLocation("location");
        if (location != null && location.getWorld() != null && !player.teleport(location)) return false;
        var items = saved.getList("items");
        if (items == null) return false;
        ItemStack[] contents = new ItemStack[player.getInventory().getContents().length];
        for (int i = 0; i < contents.length && i < items.size(); i++)
            if (items.get(i) instanceof ItemStack item) contents[i] = item.clone();
        player.closeInventory();
        player.getInventory().setContents(contents);
        player.getInventory().setHeldItemSlot(saved.getInt("slot"));
        player.setGameMode(GameMode.valueOf(saved.getString("mode", "SURVIVAL")));
        player.setAllowFlight(saved.getBoolean("allowFlight"));
        if (player.getAllowFlight()) player.setFlying(saved.getBoolean("flying"));
        player.setInvulnerable(saved.getBoolean("invulnerable"));
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        for (Object effect : saved.getList("effects", java.util.List.of()))
            if (effect instanceof PotionEffect potion) player.addPotionEffect(potion);
        var max = player.getAttribute(Attribute.MAX_ABSORPTION);
        if (max != null) player.setAbsorptionAmount(Math.clamp(saved.getDouble("absorption"), 0, max.getValue()));
        player.setHealth(Math.clamp(saved.getDouble("health", 20), 1, player.getMaxHealth()));
        player.setFoodLevel(saved.getInt("food", 20));
        player.setSaturation((float) saved.getDouble("saturation", 5));
        player.setExhaustion((float) saved.getDouble("exhaustion"));
        player.setExperienceLevelAndProgress(saved.getInt("experience"));
        player.setFireTicks(0);
        player.setFallDistance(0);
        player.getPersistentDataContainer().remove(marker);
        player.saveData();
        var values = saved.getValues(false);
        data.set(path, null);
        if (save()) return true;
        data.createSection(path, values);
        return false;
    }
}
