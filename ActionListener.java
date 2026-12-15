package com.leopar.ac;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;

import java.util.Locale;

/** Blok kirma/koyma ve envanter tiklama temelli checkler: Nuker, FastPlace, ChestStealer + NoFall icin hasar kaydi. */
public final class ActionListener implements Listener {
    private final ViolationManager vm;

    public ActionListener(ViolationManager vm) {
        this.vm = vm;
    }

    /** Nuker: ayni tick'te birden fazla blok kirma ve erisim disi blok kirma. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        PlayerData d = vm.data(p);
        if (!vm.enabled(Check.NUKER) || !vm.shouldCheck(p)) {
            d.breakStamps.clear();
            return;
        }
        long now = System.currentTimeMillis();

        double dist = p.getEyeLocation().toVector().distance(e.getBlock().getLocation().add(0.5, 0.5, 0.5).toVector());
        if (dist > 6.2) {
            vm.flag(p, Check.NUKER, 2.0, String.format(Locale.ROOT, "menzil disi blok kirma %.1f", dist));
        }

        if (p.getPing() > 150) {            // yuksek pingde paketler birikip ayni tick'te islenebilir
            d.breakStamps.clear();
            return;
        }
        d.breakStamps.addLast(now);
        while (!d.breakStamps.isEmpty() && now - d.breakStamps.peekFirst() > 60) d.breakStamps.removeFirst();
        if (d.breakStamps.size() >= 3) {
            vm.flag(p, Check.NUKER, 1.5, "60 ms icinde " + d.breakStamps.size() + " blok kirdi");
            d.breakStamps.clear();
        }
    }

    /** FastPlace: saniyede 12'den fazla blok yerlestirme (vanilla ~5-7). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        PlayerData d = vm.data(p);
        if (!vm.enabled(Check.FASTPLACE) || !vm.shouldCheck(p) || p.getPing() > 200) {
            d.placeStamps.clear();
            return;
        }
        long now = System.currentTimeMillis();
        d.placeStamps.addLast(now);
        while (!d.placeStamps.isEmpty() && now - d.placeStamps.peekFirst() > 1000) d.placeStamps.removeFirst();
        if (d.placeStamps.size() > 12) {
            vm.flag(p, Check.FASTPLACE, 1.0, d.placeStamps.size() + " blok/sn");
        }
    }

    /** ChestStealer: sandik vb. acikken 500 ms icinde 14+ tiklama (insan en fazla ~10-12/sn). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        PlayerData d = vm.data(p);
        if (!vm.enabled(Check.CHESTSTEALER) || !vm.shouldCheck(p) || p.getPing() > 150
                || e.getView().getTopInventory().getType() == InventoryType.CRAFTING) {
            d.clickStamps.clear();
            return;
        }
        long now = System.currentTimeMillis();
        d.clickStamps.addLast(now);
        while (!d.clickStamps.isEmpty() && now - d.clickStamps.peekFirst() > 500) d.clickStamps.removeFirst();
        if (d.clickStamps.size() >= 14) {
            vm.flag(p, Check.CHESTSTEALER, 1.5, d.clickStamps.size() + " tiklama / 500 ms");
            d.clickStamps.clear();
        }
    }

    /** NoFall icin: dusus hasari olayi (iptal edilse bile gelir). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL || !(e.getEntity() instanceof Player p)) return;
        vm.data(p).lastFallDamage = System.currentTimeMillis();
    }
}
