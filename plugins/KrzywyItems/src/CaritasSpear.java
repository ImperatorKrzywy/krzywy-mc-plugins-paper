package com.imperatorkrzywy.krzywyitems;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

final class CaritasSpear implements Listener {
    private static final double MAX_HP = 20;
    private static final NamespacedKey HORDE = java.util.Objects.requireNonNull(NamespacedKey.fromString("krzywyevents:horda_zapis"));
    private final KrzywyItems plugin;
    private final NamespacedKey mark;
    private final NamespacedKey shield;
    private final Map<UUID, Long> ready = new HashMap<>();
    private record ChargeHit(UUID player, EntityDamageEvent event) {}
    private final Map<UUID, ChargeHit> finishingBlows = new HashMap<>();

    CaritasSpear(KrzywyItems plugin) {
        this.plugin = plugin;
        mark = new NamespacedKey(plugin, "dzida_caritas");
        shield = new NamespacedKey(plugin, "caritas_absorption");
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getOnlinePlayers().forEach(this::syncShield);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::syncShield), 5L, 5L);
    }

    ItemStack create() {
        var item = new ItemStack(Material.NETHERITE_SPEAR);
        item.editMeta(meta -> {
            meta.displayName(Component.text("Dźida Miłosierdzia Caritas", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
            meta.lore(java.util.List.of(Component.text("Szarża: +8 obrażeń oraz fala wokół celu.", NamedTextColor.RED),
                Component.text("Dobij wrogiego moba szarżą: +4 złote serca, maks. 10.", NamedTextColor.YELLOW)));
            meta.setItemModel(plugin.modelFor("dzida_caritas", true));
            meta.addEnchant(Enchantment.UNBREAKING, 5, true);
            meta.getPersistentDataContainer().set(mark, PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    private double shield(Player player) {
        return player.getPersistentDataContainer().getOrDefault(shield, PersistentDataType.DOUBLE, 0.0);
    }

    private void setShield(Player player, double points) {
        if (points > 0) player.getPersistentDataContainer().set(shield, PersistentDataType.DOUBLE, points);
        else player.getPersistentDataContainer().remove(shield);
    }

    private void syncShield(Player player) {
        if (inHorde(player)) return;
        var max = player.getAttribute(Attribute.MAX_ABSORPTION);
        if (max == null) return;
        double remaining = Math.min(shield(player), player.getAbsorptionAmount());
        setShield(player, remaining);
        var modifier = max.getModifier(shield);
        if (remaining > 0 && modifier == null) {
            max.addModifier(new AttributeModifier(shield, MAX_HP, AttributeModifier.Operation.ADD_NUMBER));
        } else if (remaining == 0 && modifier != null) max.removeModifier(modifier);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void charge(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player) || !(event.getEntity() instanceof Enemy)
            || !event.getDamageSource().getDamageType().equals(DamageType.SPEAR)) return;
        if (!player.hasActiveItem()) return;
        ItemStack weapon = player.getActiveItem();
        if (weapon == null || weapon.getType() != Material.NETHERITE_SPEAR || !weapon.hasItemMeta()
            || !weapon.getItemMeta().getPersistentDataContainer().has(mark, PersistentDataType.BYTE)) return;
        var target = event.getEntity();
        var center = target.getLocation();
        UUID hit = target.getUniqueId();
        ChargeHit chargeHit = new ChargeHit(player.getUniqueId(), event);
        finishingBlows.put(hit, chargeHit);
        Bukkit.getScheduler().runTask(plugin, () -> finishingBlows.remove(hit, chargeHit));
        long now = System.nanoTime();
        if (now < ready.getOrDefault(player.getUniqueId(), now)) return;
        ready.put(player.getUniqueId(), now + 12_000_000_000L);
        event.setDamage(event.getDamage() + 8);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (event.isCancelled() || event.getFinalDamage() <= 0 || !player.isOnline() || player.getWorld() != center.getWorld()) return;
            center.getWorld().spawnParticle(Particle.DUST, center.clone().add(0, 1, 0), 24, 1, .45, 1,
                new Particle.DustOptions(Color.fromRGB(0xEAC25B), 1.15f));
            center.getWorld().spawnParticle(Particle.DUST, center.clone().add(0, 1, 0), 20, .9, .35, .9,
                new Particle.DustOptions(Color.fromRGB(0xBD1842), 1.15f));
            center.getWorld().playSound(center, Sound.ITEM_TRIDENT_HIT, .8f, 1.25f);
            for (var entity : center.getWorld().getNearbyEntities(center, 4, 4, 4)) {
                if (!(entity instanceof LivingEntity mob) || !(mob instanceof Enemy) || entity.getUniqueId().equals(hit)
                    || mob.getLocation().distanceSquared(center) > 16) continue;
                double before = mob.getHealth();
                mob.damage(6, player);
                if (mob.isValid() && mob.getHealth() < before) {
                    var direction = mob.getLocation().toVector().subtract(center.toVector()).setY(0);
                    if (direction.lengthSquared() > .001) mob.setVelocity(direction.normalize().multiply(.7).setY(.24));
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void shieldDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || inHorde(player) || !event.isApplicable(EntityDamageEvent.DamageModifier.ABSORPTION)) return;
        double remaining = shield(player);
        if (remaining > 0)
            setShield(player, Math.max(0, remaining + event.getDamage(EntityDamageEvent.DamageModifier.ABSORPTION)));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void defeat(EntityDeathEvent event) {
        ChargeHit hit = finishingBlows.remove(event.getEntity().getUniqueId());
        if (hit == null || event.getEntity().getLastDamageCause() != hit.event || hit.event.isCancelled()) return;
        Player player = Bukkit.getPlayer(hit.player);
        if (player == null || player.isDead() || inHorde(player)) return;
        var max = player.getAttribute(Attribute.MAX_ABSORPTION);
        if (max == null) return;
        double current = Math.min(shield(player), player.getAbsorptionAmount());
        double gain = Math.min(8, MAX_HP - current);
        if (gain <= 0) return;
        if (max.getModifier(shield) == null)
            max.addModifier(new AttributeModifier(shield, MAX_HP, AttributeModifier.Operation.ADD_NUMBER));
        player.setAbsorptionAmount(Math.min(max.getValue(), player.getAbsorptionAmount() + gain));
        setShield(player, current + gain);
        player.sendActionBar(Component.text("Dźida Miłosierdzia • " + ((current + gain) / 2) + "/10 złotych serc", NamedTextColor.GOLD));
    }

    private boolean inHorde(Player player) {
        return player.getPersistentDataContainer().has(HORDE, PersistentDataType.BYTE);
    }

    @EventHandler public void playerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (inHorde(player)) return;
        setShield(player, 0);
        syncShield(player);
    }

    @EventHandler public void join(PlayerJoinEvent event) { syncShield(event.getPlayer()); }
    @EventHandler public void quit(PlayerQuitEvent event) { ready.remove(event.getPlayer().getUniqueId()); }
}
