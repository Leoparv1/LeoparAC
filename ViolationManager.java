package com.leopar.ac;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ViolationManager {
    private final LeoparAC plugin;
    private final Map<UUID, PlayerData> map = new ConcurrentHashMap<>();
    private final Set<UUID> alertsOff = ConcurrentHashMap.newKeySet();
    /** [enabled(1/0), alertVl, punishVl, decay, punishable(1/0)] */
    private final EnumMap<Check, double[]> cfg = new EnumMap<>(Check.class);

    public volatile double tps = 20.0;

    // genel ayarlar
    public boolean punishMode = true;
    public boolean cancelHits = true;
    public boolean checkMobs = false;
    public boolean debug = false;
    public long graceMs = 3000;
    public long punishCooldownMs = 30000;
    public double minTps = 17.5;
    public String punishCommand = "acpunish %player% %check%";
    public String prefix = "&8[&cLeoparAC&8] ";
    public String bedrockPrefix = ".";

    // kontrol ayarlari
    public double reachMax = 3.0;
    public double reachTol = 0.30;
    public double angleExpand = 0.25;
    public double lagExtraMs = 120;
    public double maxCps = 22;
    public double minClickStd = 6.0;
    public double snapDeg = 35.0;
    public double aimLockMean = 1.4;
    public double aimLockStd = 0.45;
    public double gcdFit = 0.6;
    public double elytraMaxSpeed = 4.5;
    public double elytraAimMean = 2.0;
    public double trackError = 1.2;
    public double trackLosRate = 0.8;
    public int trackTicks = 15;

    public ViolationManager(LeoparAC plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        FileConfiguration c = plugin.getConfig();
        punishMode = !"alert-only".equalsIgnoreCase(c.getString("mode", "alert-only"));
        punishCommand = c.getString("punish-command", "acpunish %player% %check%");
        punishCooldownMs = (long) (c.getDouble("punish-cooldown-seconds", 30) * 1000);
        prefix = c.getString("alert-prefix", "&8[&cLeoparAC&8] ");
        bedrockPrefix = c.getString("bedrock-prefix", ".");
        minTps = c.getDouble("min-tps", 17.5);
        graceMs = (long) (c.getDouble("join-grace-seconds", 3) * 1000);
        checkMobs = c.getBoolean("check-mobs", false);
        cancelHits = c.getBoolean("cancel-hits", true);
        debug = c.getBoolean("debug", false);

        String s = "settings.";
        reachMax = c.getDouble(s + "reach-max", 3.0);
        reachTol = c.getDouble(s + "reach-tolerance", 0.30);
        angleExpand = c.getDouble(s + "angle-expand", 0.25);
        lagExtraMs = c.getDouble(s + "lag-compensation-extra-ms", 120);
        maxCps = c.getDouble(s + "max-cps", 22);
        minClickStd = c.getDouble(s + "autoclick-min-stddev-ms", 6.0);
        snapDeg = c.getDouble(s + "snap-degrees", 35.0);
        aimLockMean = c.getDouble(s + "aimlock-mean-error", 1.4);
        aimLockStd = c.getDouble(s + "aimlock-stddev", 0.45);
        gcdFit = c.getDouble(s + "gcd-min-fit", 0.6);
        elytraMaxSpeed = c.getDouble(s + "elytra-max-speed", 4.5);
        elytraAimMean = c.getDouble(s + "elytra-aim-mean-error", 2.0);
        trackError = c.getDouble(s + "elytra-track-error", 1.2);
        trackLosRate = c.getDouble(s + "elytra-track-min-los-rate", 0.8);
        trackTicks = c.getInt(s + "elytra-track-ticks", 15);

        cfg.clear();
        for (Check ch : Check.values()) {
            String k = "checks." + ch.id + ".";
            cfg.put(ch, new double[]{
                    c.getBoolean(k + "enabled", true) ? 1 : 0,
                    c.getDouble(k + "alert-vl", ch.alertVl),
                    c.getDouble(k + "punish-vl", ch.punishVl),
                    c.getDouble(k + "decay-per-second", ch.decayPerSecond),
                    c.getBoolean(k + "punish", ch.punishable) ? 1 : 0
            });
        }
    }

    public PlayerData data(Player p) {
        return map.computeIfAbsent(p.getUniqueId(), PlayerData::new);
    }

    public PlayerData peek(UUID id) {
        return map.get(id);
    }

    public void remove(UUID id) {
        map.remove(id);
    }

    public boolean toggleAlerts(UUID id) {
        if (alertsOff.remove(id)) return true;
        alertsOff.add(id);
        return false;
    }

    /** Bu oyuncu icin kontrol yapilmali mi? */
    public boolean shouldCheck(Player p) {
        PlayerData d = data(p);
        long now = System.currentTimeMillis();
        if (now >= d.nextPermCheck) {
            d.bypass = p.hasPermission("leoparac.bypass");
            d.nextPermCheck = now + 5000;
        }
        if (d.bypass) return false;
        GameMode gm = p.getGameMode();
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) return false;
        if (!bedrockPrefix.isEmpty() && p.getName().startsWith(bedrockPrefix)) return false;
        if (now - d.joinTime < graceMs) return false;
        return tps >= minTps;
    }

    public boolean enabled(Check c) {
        return cfg.get(c)[0] != 0;
    }

    public void flag(Player p, Check c, double add, String info) {
        double[] cs = cfg.get(c);
        if (cs[0] == 0) return;
        PlayerData d = data(p);
        double v = d.vl.merge(c, add, Double::sum);
        if (debug) {
            plugin.getLogger().info(String.format(Locale.ROOT, "[debug] %s %s +%.2f = %.2f (%s)", p.getName(), c.punishName, add, v, info));
        }
        if (v >= cs[1]) alert(p, c, d, v, info);
        if (v >= cs[2]) punish(p, c, d, v, cs[4] != 0);
    }

    private void alert(Player p, Check c, PlayerData d, double v, String info) {
        long now = System.currentTimeMillis();
        Long last = d.lastAlert.get(c);
        if (last != null && now - last < 1000) return;
        d.lastAlert.put(c, now);
        String msg = ChatColor.translateAlternateColorCodes('&',
                prefix + "&f" + p.getName() + " &7> &c" + c.punishName
                        + " &7(VL &f" + String.format(Locale.ROOT, "%.1f", v) + "&7) &8| &7" + info
                        + " &8| &7ping " + p.getPing());
        for (Player s : Bukkit.getOnlinePlayers()) {
            if (s.hasPermission("leoparac.alerts") && !alertsOff.contains(s.getUniqueId())) s.sendMessage(msg);
        }
        Bukkit.getConsoleSender().sendMessage(msg);
    }

    private void punish(Player p, Check c, PlayerData d, double v, boolean punishable) {
        long now = System.currentTimeMillis();
        if (now - d.lastPunish < punishCooldownMs) return;
        d.lastPunish = now;

        if (!punishMode || !punishable) {
            plugin.getLogger().warning(String.format(Locale.ROOT,
                    "%s icin %s esigi asildi (VL %.1f) - ceza uygulanmadi (alert-only / punish:false).", p.getName(), c.punishName, v));
            d.vl.remove(c);
            return;
        }

        d.vl.clear();
        final String cmd = punishCommand
                .replace("%player%", p.getName())
                .replace("%check%", c.punishName)
                .replace("%vl%", String.format(Locale.ROOT, "%.1f", v));
        plugin.getLogger().warning("CEZA: " + p.getName() + " -> " + c.punishName + " | komut: " + cmd);
        Bukkit.getScheduler().runTask(plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd));
    }

    public void decayAll() {
        for (PlayerData d : map.values()) {
            if (d.vl.isEmpty()) continue;
            d.vl.replaceAll((k, v) -> Math.max(0.0, v - cfg.get(k)[3]));
            d.vl.values().removeIf(v -> v <= 0.0001);
        }
    }
}
