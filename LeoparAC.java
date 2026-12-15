package com.leopar.ac;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import org.bukkit.util.Vector;

import java.util.ArrayDeque;

public final class LeoparAC extends JavaPlugin {
    private ViolationManager vm;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        vm = new ViolationManager(this);

        getServer().getPluginManager().registerEvents(new CombatListener(vm), this);
        getServer().getPluginManager().registerEvents(new MovementListener(vm), this);
        getServer().getPluginManager().registerEvents(new ClickListener(vm), this);
        getServer().getPluginManager().registerEvents(new AntiTotem(vm), this);
        getServer().getPluginManager().registerEvents(new ActionListener(vm), this);
        getServer().getPluginManager().registerEvents(vm.bans(), this);

        PluginCommand cmd = getCommand("leoparac");
        if (cmd != null) {
            LeoparCommand lc = new LeoparCommand(this, vm);
            cmd.setExecutor(lc);
            cmd.setTabCompleter(lc);
        }

        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
        getServer().getScheduler().runTaskTimer(this, this::secondTick, 20L, 20L);
        getServer().getScheduler().runTaskTimerAsynchronously(this, vm::flushRecords, 20L, 20L);

        getLogger().info("LeoparAC aktif | mod: " + (vm.punishMode ? "punish" : "alert-only"));
        vm.discord().status("LeoparAC baslatildi | mod: " + (vm.punishMode ? "punish" : "alert-only"));
    }

    @Override
    public void onDisable() {
        if (vm != null) {
            vm.flushRecords();
            vm.discord().status("LeoparAC kapatildi");
            vm.discord().shutdown();
        }
    }

    /** Her tick: hedef olarak konum gecmisini tut (lag compensation). */
    private void tick() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = vm.data(p);
            d.history.addLast(new PlayerData.Snap(now, p.getBoundingBox().clone()));
            while (!d.history.isEmpty() && now - d.history.peekFirst().time() > 1500) d.history.removeFirst();
            velocityTick(p, d, now);
            MovementListener.fallTick(vm, p, d, now);
            if (d.pendAngle != null && now - d.pendAngle.time() > 120) {
                // oyuncu rotasyon/pozisyon paketi gondermedi: rotasyon degismedi demektir
                CombatListener.resolveAngle(vm, p, d, p.getLocation().getYaw(), p.getLocation().getPitch(), now);
            }
        }
    }

    /** Knockback sonrasi ilk 450ms'de oyuncunun KB yonundeki en iyi tick basina hareketi olculur. */
    private void velocityTick(Player p, PlayerData d, long now) {
        Vector pos = p.getLocation().toVector();
        if (d.kbMag > 0) {
            if (now > d.kbEnd) {
                if (d.kbSamples >= 5 && d.kbBest < 0.35 * d.kbMag && vm.shouldCheck(p)) {
                    vm.flag(p, Check.VELOCITY, 1.5, String.format(java.util.Locale.ROOT,
                            "kb=%.2f en iyi tepki=%.2f", d.kbMag, Math.max(0.0, d.kbBest)));
                }
                d.kbMag = 0;
            } else if (now >= d.kbStart && d.lastTickPos != null) {
                double proj = (pos.getX() - d.lastTickPos.getX()) * d.kbX + (pos.getZ() - d.lastTickPos.getZ()) * d.kbZ;
                d.kbBest = Math.max(d.kbBest, proj);
                d.kbSamples++;
            }
        }
        d.lastTickPos = pos;
    }

    /** Her saniye: VL azalt, TPS guncelle, NoSwing kontrolu. */
    private void secondTick() {
        vm.tps = Bukkit.getTPS()[0];
        vm.decayAll();

        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = vm.data(p);
            prune(d.attackStamps, now - 3000);
            prune(d.swingStamps, now - 3000);

            // ping dalgalanmasi: son 6 saniyede 120ms'den fazla oynadiysa 4 sn kontrol yapma
            d.pingSamples.addLast(p.getPing());
            if (d.pingSamples.size() > 6) d.pingSamples.removeFirst();
            int mn = Integer.MAX_VALUE;
            int mx = 0;
            for (int x : d.pingSamples) {
                mn = Math.min(mn, x);
                mx = Math.max(mx, x);
            }
            if (d.pingSamples.size() >= 3 && mx - mn > vm.pingJitterLimit) d.unstableUntil = now + 4000;

            if (!vm.shouldCheck(p)) continue;

            int attacks = 0;
            for (long t : d.attackStamps) {
                if (t <= now - 300) attacks++;
            }
            int swings = d.swingStamps.size();
            if (attacks - swings >= 3) {
                vm.flag(p, Check.NOSWING, 2.0, "vurus=" + attacks + " swing=" + swings);
            }
        }
    }

    private static void prune(ArrayDeque<Long> q, long cutoff) {
        while (!q.isEmpty() && q.peekFirst() < cutoff) q.pollFirst();
    }
}
