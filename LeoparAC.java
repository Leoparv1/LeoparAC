package com.leopar.ac;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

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

        PluginCommand cmd = getCommand("leoparac");
        if (cmd != null) {
            LeoparCommand lc = new LeoparCommand(this, vm);
            cmd.setExecutor(lc);
            cmd.setTabCompleter(lc);
        }

        getServer().getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
        getServer().getScheduler().runTaskTimer(this, this::secondTick, 20L, 20L);

        getLogger().info("LeoparAC aktif | mod: " + (vm.punishMode ? "punish" : "alert-only"));
    }

    /** Her tick: hedef olarak konum gecmisini tut (lag compensation). */
    private void tick() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = vm.data(p);
            d.history.addLast(new PlayerData.Snap(now, p.getBoundingBox().clone()));
            while (!d.history.isEmpty() && now - d.history.peekFirst().time() > 1500) d.history.removeFirst();
        }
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
