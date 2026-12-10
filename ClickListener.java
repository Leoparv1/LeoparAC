package com.leopar.ac;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageAbortEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;

import java.util.Locale;

/** Swing kaydi, AutoClicker (CPS + desen) ve NoSwing icin swing damgalari. */
public final class ClickListener implements Listener {
    private final ViolationManager vm;

    public ClickListener(ViolationManager vm) {
        this.vm = vm;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(PlayerAnimationEvent e) {
        if (e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        Player p = e.getPlayer();
        PlayerData d = vm.data(p);
        long nowMs = System.currentTimeMillis();
        double t = System.nanoTime() / 1_000_000.0;

        d.swingStamps.addLast(nowMs);
        vm.rec(p.getUniqueId(), "S," + nowMs);
        if (d.digging && nowMs - d.lastSwing > 1500) d.digging = false;
        d.lastSwing = nowMs;

        if (d.digging) return;                 // blok kirarken surekli swing normaldir
        if (!vm.shouldCheck(p)) return;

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

                // Istemci tiklari 50ms'lik tick'lere oturur: aralik dizisi tick cinsinden periyodik mi?
                int ti = Math.max(1, (int) Math.round(iv / 50.0));
                d.clickTicks.addLast(ti);
                if (d.clickTicks.size() > 60) d.clickTicks.removeFirst();
                if (d.clickTicks.size() >= 40 && MathUtil.mean(d.clickIntervals) < 200.0 && isPeriodic(d.clickTicks)) {
                    vm.flag(p, Check.AUTOCLICK_PATTERN, 1.5, "periyodik tik deseni");
                    d.clickTicks.clear();
                }
                if (d.clickIntervals.size() >= 40) {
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

    /** Dizi, 1..8 uzunlugunda bir periyotla %95+ tekrar ediyor mu? Insan tiklamasi bunu yapamaz. */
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

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDig(BlockDamageEvent e) {
        vm.data(e.getPlayer()).digging = true;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDigAbort(BlockDamageAbortEvent e) {
        vm.data(e.getPlayer()).digging = false;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreak(BlockBreakEvent e) {
        vm.data(e.getPlayer()).digging = false;
    }
}
