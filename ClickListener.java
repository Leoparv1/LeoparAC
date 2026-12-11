package com.leopar.ac;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerInteractEvent;

import java.util.Locale;

/**
 * Swing kaydi (NoSwing icin) ve AutoClicker analizi.
 *
 * ONEMLI: Tiklama olarak SADECE (1) varlıga saldiri ve (2) havaya sol tik sayilir.
 * Blok kirarken ve blok yerlestirirken istemci her tick swing yollar; bunlar tiklama sayilmaz.
 */
public final class ClickListener implements Listener {
    private final ViolationManager vm;

    public ClickListener(ViolationManager vm) {
        this.vm = vm;
    }

    /** Her swing: sadece NoSwing kontrolu icin damga tutulur. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(PlayerAnimationEvent e) {
        if (e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        PlayerData d = vm.data(e.getPlayer());
        long nowMs = System.currentTimeMillis();
        d.swingStamps.addLast(nowMs);
        d.lastSwing = nowMs;
        vm.rec(e.getPlayer().getUniqueId(), "S," + nowMs);
    }

    /** Havaya sol tik (blok kirma/yerlestirme bu olayi uretmez). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onAirClick(PlayerInteractEvent e) {
        if (e.getAction() != Action.LEFT_CLICK_AIR) return;
        Player p = e.getPlayer();
        click(vm, p, vm.data(p));
    }

    /** Hem saldiri (CombatListener) hem havaya tik buradan gecer; ayni tiklama iki kez sayilmaz. */
    public static void click(ViolationManager vm, Player p, PlayerData d) {
        double t = System.nanoTime() / 1_000_000.0;

        // ayni tiklamanin cift sayimi (saldiri + havaya tik): 25ms icindekiler birlestirilir
        if (d.lastClickT > 0 && t - d.lastClickT < 25.0) return;

        // yuksek ping / dusuk TPS / muaf oyuncu: paketler toplu geldigi icin sure olcumu guvenilmez
        if (p.getPing() > vm.clickMaxPing || !vm.shouldCheck(p)) {
            d.clicks.clear();
            d.clickIntervals.clear();
            d.clickTicks.clear();
            d.lastClickT = 0;
            return;
        }

        // CPS
        d.clicks.addLast(t);
        while (!d.clicks.isEmpty() && t - d.clicks.peekFirst() > 1000.0) d.clicks.removeFirst();
        int cps = d.clicks.size();
        if (cps > vm.maxCps) {
            vm.flag(p, Check.AUTOCLICK_CPS, 0.5, "cps=" + cps);
        }

        // Aralik deseni
        if (d.lastClickT > 0) {
            double iv = t - d.lastClickT;
            if (iv > 400.0) {
                d.clickIntervals.clear();
                d.clickTicks.clear();
            } else {
                d.clickIntervals.addLast(iv);
                if (d.clickIntervals.size() > 60) d.clickIntervals.removeFirst();

                int ti = Math.max(1, (int) Math.round(iv / 50.0));
                d.clickTicks.addLast(ti);
                if (d.clickTicks.size() > 60) d.clickTicks.removeFirst();

                if (d.clickTicks.size() >= 60 && MathUtil.mean(d.clickIntervals) < 200.0 && isPeriodic(d.clickTicks)) {
                    vm.flag(p, Check.AUTOCLICK_PATTERN, 1.5, "periyodik tik deseni");
                    d.clickTicks.clear();
                }
                if (d.clickIntervals.size() >= 50) {
                    double mean = MathUtil.mean(d.clickIntervals);
                    double std = MathUtil.std(d.clickIntervals);
                    if (mean < 160.0 && std < vm.minClickStd) {
                        vm.flag(p, Check.AUTOCLICK_PATTERN, 1.5, String.format(Locale.ROOT,
                                "ort=%.1fms std=%.2fms", mean, std));
                        d.clickIntervals.clear();
                    }
                }
            }
        }
        d.lastClickT = t;
    }

    /** Dizi, 1..8 uzunlugunda bir periyotla %95+ tekrar ediyor mu? */
    private static boolean isPeriodic(java.util.Collection<Integer> c) {
        int n = c.size();
        int[] a = new int[n];
        int i = 0;
        for (int v : c) a[i++] = v;
        for (int per = 1; per <= 8; per++) {
            int matches = 0;
            for (int k = 0; k + per < n; k++) {
                if (a[k] == a[k + per]) matches++;
            }
            if (matches >= 0.95 * (n - per)) return true;
        }
        return false;
    }
}
