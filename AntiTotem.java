package com.leopar.ac;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Locale;

/**
 * Anti AutoTotem. BAN ATMAZ: sadece oyuncuyu uyarir ve hileli hizda totem takmayi engeller.
 *
 * Mantik: totem patlayinca (EntityResurrectEvent) yenisini offhand'e takmak icin insanin
 * tepki suresi (pingden sonra) en az ~150-250 ms'dir. AutoTotem ise pingden hemen sonra takar.
 * Art arda 'trigger-after' kez cok hizli takarsa uyarilir ve 'block-seconds' boyunca, pop'tan sonraki
 * cok hizli takma denemeleri iptal edilir.
 */
public final class AntiTotem implements Listener {
    private final ViolationManager vm;

    public AntiTotem(ViolationManager vm) {
        this.vm = vm;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPop(EntityResurrectEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        PlayerData d = vm.data(p);
        d.lastPop = System.currentTimeMillis();
        d.popEquipped = false;
    }

    /** F tusu ile el degistirme. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (isTotem(e.getOffHandItem()) && tooFast(e.getPlayer())) e.setCancelled(true);
    }

    /** Envanterde totemi offhand'e koyma (imlecle, F ile uzerine gelip degistirme). */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        ItemStack moving = null;
        if (e.getClick() == ClickType.SWAP_OFFHAND) {
            moving = e.getCurrentItem();
        } else if (e.getClickedInventory() instanceof PlayerInventory && e.getSlot() == 40) {
            moving = e.getCursor();
        }
        if (isTotem(moving) && tooFast(p)) e.setCancelled(true);
    }

    private static boolean isTotem(ItemStack it) {
        return it != null && it.getType() == Material.TOTEM_OF_UNDYING;
    }

    /** @return true: bu takma denemesi iptal edilmeli */
    private boolean tooFast(Player p) {
        if (!vm.antiTotem || p.hasPermission("leoparac.bypass")) return false;
        PlayerData d = vm.data(p);
        long now = System.currentTimeMillis();
        long dt = now - d.lastPop;
        if (d.lastPop == 0 || dt < 0 || dt > 1500) return false;
        long react = dt - p.getPing();           // pingden sonra gecen gercek tepki suresi

        if (now < d.totemBlockUntil) {            // zaten uyarilmis oyuncu: cok hizli denemeleri engelle
            if (react < vm.totemReactMs) {
                warn(p, d, now, react);
                return true;
            }
            return false;
        }

        if (d.popEquipped) return false;          // bu pop icin ilk takma zaten degerlendirildi
        d.popEquipped = true;
        if (react < vm.totemReactMs) {
            d.totemHits++;
            if (d.totemHits >= vm.totemTrigger) {
                d.totemBlockUntil = now + vm.totemBlockMs;
                warn(p, d, now, react);
                return true;
            }
        } else {
            d.totemHits = 0;
        }
        return false;
    }

    private void warn(Player p, PlayerData d, long now, long react) {
        if (now - d.lastTotemWarn < 10000) return;
        d.lastTotemWarn = now;
        p.sendMessage(vm.messages().get("anti-totem.warning", "player", p.getName()));
        String line = String.format(Locale.ROOT, "AUTOTOTEM-UYARI | %s | tepki=%dms ping=%d", p.getName(), react, p.getPing());
        vm.log(line);
        if (vm.totemNotifyStaff) vm.notifyStaff("&e" + p.getName() + " &7auto-totem suphesi (tepki " + react + " ms) - uyarildi, ban yok.");
    }
}
