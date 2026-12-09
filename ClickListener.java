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
            } else {
                d.clickIntervals.addLast(iv);
                if (d.clickIntervals.size() > 60) d.clickIntervals.removeFirst();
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
