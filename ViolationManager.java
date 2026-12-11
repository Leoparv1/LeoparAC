package com.leopar.ac;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.EnumMap;
import java.util.List;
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

    private static final Check[] AIM_FAMILY = {Check.AIM_LERP, Check.AIM_LOCK, Check.AIM_SNAP,
            Check.AIM_SMOOTH, Check.ANGLE, Check.ELYTRA_AIM, Check.ELYTRA_TRACK};

    // ceza yontemi
    public String punishMethod = "auto";
    public boolean correlation = false;
    public boolean logToFile = true;
    public String[] directDurations = {"1d", "7d", "30d"};
    public int permAfter = 3;
    public String directReason = "@Leopar";
    public String cmdTemp = "tempban %player% %duration% %reason%";
    public String cmdPerm = "ban %player% %reason%";
    private DiscordLogger discord;
    private File offensesFile;
    private YamlConfiguration offenses;

    // genel ayarlar
    public boolean punishMode = true;
    public boolean cancelHits = false;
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
    public double reachTol = 0.18;
    public double angleExpand = 0.25;
    public double lagExtraMs = 120;
    public double maxCps = 26;
    public int maxPing = 450;
    public int clickMaxPing = 300;
    public double minClickStd = 6.0;
    public double snapDeg = 35.0;
    public double aimLockMean = 1.4;
    public double aimLockStd = 0.45;
    public double gcdFit = 0.6;
    public double elytraMaxSpeed = 4.5;
    public double elytraAimMean = 2.0;
    public double trackError = 0.30;
    public double trackLosRate = 0.5;
    public int trackTicks = 10;
    public double[] lerpFactors = {0.55};
    public double lerpMaxTurn = 28.0;
    public int lerpStreak = 7;

    public ViolationManager(LeoparAC plugin) {
        this.plugin = plugin;
        reload();
        offensesFile = new File(plugin.getDataFolder(), "offenses.yml");
        offenses = YamlConfiguration.loadConfiguration(offensesFile);
        discord = new DiscordLogger(plugin);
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
        cancelHits = c.getBoolean("cancel-hits", false);
        debug = c.getBoolean("debug", false);
        punishMethod = c.getString("punish-method", "auto").toLowerCase(Locale.ROOT);
        correlation = c.getBoolean("correlation", false);
        logToFile = c.getBoolean("log-to-file", true);
        List<String> dl = c.getStringList("direct-ban.durations");
        directDurations = dl.isEmpty() ? new String[]{"1d", "7d", "30d"} : dl.toArray(new String[0]);
        permAfter = c.getInt("direct-ban.permanent-after", 3);
        directReason = c.getString("direct-ban.reason", "@Leopar");
        cmdTemp = c.getString("direct-ban.command-temp", "tempban %player% %duration% %reason%");
        cmdPerm = c.getString("direct-ban.command-perm", "ban %player% %reason%");

        String s = "settings.";
        reachMax = c.getDouble(s + "reach-max", 3.0);
        reachTol = c.getDouble(s + "reach-tolerance", 0.18);
        angleExpand = c.getDouble(s + "angle-expand", 0.25);
        lagExtraMs = c.getDouble(s + "lag-compensation-extra-ms", 120);
        maxCps = c.getDouble(s + "max-cps", 26);
        maxPing = c.getInt(s + "max-ping", 450);
        clickMaxPing = c.getInt(s + "click-max-ping", 300);
        minClickStd = c.getDouble(s + "autoclick-min-stddev-ms", 6.0);
        snapDeg = c.getDouble(s + "snap-degrees", 35.0);
        aimLockMean = c.getDouble(s + "aimlock-mean-error", 1.4);
        aimLockStd = c.getDouble(s + "aimlock-stddev", 0.45);
        gcdFit = c.getDouble(s + "gcd-min-fit", 0.6);
        elytraMaxSpeed = c.getDouble(s + "elytra-max-speed", 4.5);
        elytraAimMean = c.getDouble(s + "elytra-aim-mean-error", 2.0);
        trackError = c.getDouble(s + "elytra-track-error", 0.30);
        trackLosRate = c.getDouble(s + "elytra-track-min-los-rate", 0.5);
        trackTicks = c.getInt(s + "elytra-track-ticks", 10);
        java.util.List<Double> lf = c.getDoubleList(s + "lerp-factors");
        if (lf.isEmpty()) lf = java.util.List.of(0.55);
        lerpFactors = new double[lf.size()];
        for (int i = 0; i < lf.size(); i++) lerpFactors[i] = lf.get(i);
        lerpMaxTurn = c.getDouble(s + "lerp-max-turn", 28.0);
        lerpStreak = c.getInt(s + "lerp-streak", 7);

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
        if (discord != null) discord.reload();
    }

    public DiscordLogger discord() {
        return discord;
    }

    /** Oyuncunun aktif ihlallerini "check  VL" satirlari olarak verir. */
    public String vlSummary(PlayerData d) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Check, Double> en : d.vl.entrySet()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(String.format(Locale.ROOT, "%-22s %.1f", en.getKey().punishName, en.getValue()));
        }
        return sb.toString();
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
        if (p.getPing() > maxPing) return false;   // asiri yuksek ping: olcumler guvenilmez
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
        if (c == Check.AIM_LERP || c == Check.ELYTRA_TRACK || c == Check.ELYTRA_AIM) {
            d.cancelUntil = System.currentTimeMillis() + 3000;   // supheli oyuncunun vuruslari iptal edilir
        }
        if (v >= cs[1]) alert(p, c, d, v, info);
        if (v >= cs[2]) {
            punish(p, c, d, v, cs[4] != 0);
        } else if (correlation) {
            checkCorrelation(p, d);
        }
    }

    /**
     * Tek basina ban icin yetmeyen ama birlikte guclu kanit olusturan checkleri birlestirir:
     * Aim-GCD (tek basina sadece uyari) + baska bir nisan imzasi, ya da 4+ farkli check.
     */
    private void checkCorrelation(Player p, PlayerData d) {
        double gcd = d.vl.getOrDefault(Check.AIM_GCD, 0.0);
        double aim = 0;
        for (Check k : AIM_FAMILY) aim += d.vl.getOrDefault(k, 0.0);
        int distinct = 0;
        double sum = 0;
        for (Map.Entry<Check, Double> en : d.vl.entrySet()) {
            if (en.getValue() >= 1.5) {
                distinct++;
                sum += en.getValue();
            }
        }
        boolean hit = (gcd >= cfg.get(Check.AIM_GCD)[1] && aim >= 3.0) || (distinct >= 4 && sum >= 10.0);
        if (!hit) return;
        String info = String.format(Locale.ROOT, "gcd=%.1f aim=%.1f farkli_check=%d toplam=%.1f", gcd, aim, distinct, sum);
        alert(p, Check.CORRELATION, d, sum, info);
        punish(p, Check.CORRELATION, d, sum, true);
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
        log(String.format(Locale.ROOT, "ALERT | %s | %s | VL %.1f | %s | ping %d", p.getName(), c.punishName, v, info, p.getPing()));

        d.alertCount++;
        d.addRecent(String.format(Locale.ROOT, "%s %s VL%.1f %s", java.time.LocalTime.now().withNano(0), c.punishName, v, info));
        if (discord.wantsAlert(p.getUniqueId(), c)) {
            discord.alert(discord.snap(p, d), c, v, cfg.get(c)[2], info);
        }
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

        final String history = vlSummary(d);                       // temizlemeden once: ban aninin gecmisi
        final String recent = String.join("\n", d.recentAlerts);
        final DiscordLogger.Snap snap = discord.isEnabled() ? discord.snap(p, d) : null;
        d.vl.clear();
        final String name = p.getName();
        final UUID id = p.getUniqueId();
        final String check = c.punishName;
        final String vlText = String.format(Locale.ROOT, "%.1f", v);
        plugin.getLogger().warning("CEZA: " + name + " -> " + check + " (VL " + vlText + ")");
        log("PUNISH | " + name + " | " + check + " | VL " + vlText);

        Bukkit.getScheduler().runTask(plugin, () -> {
            String method;
            String used;
            int offenseNo = 0;
            if (punishMethod.equals("direct")) {
                used = directBan(name, id, check);
                method = "direct";
                offenseNo = offenses.getInt(id.toString(), 0);
            } else {
                String cmd = punishCommand
                        .replace("%player%", name)
                        .replace("%check%", check)
                        .replace("%vl%", vlText);
                boolean ok = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
                if (ok || !punishMethod.equals("auto")) {
                    used = cmd;
                    method = "skript";
                } else {
                    plugin.getLogger().warning("'" + cmd + "' calismadi (Skript yuklu degil mi?), dogrudan tempban'a geciliyor.");
                    used = directBan(name, id, check);
                    method = "direct (yedek)";
                    offenseNo = offenses.getInt(id.toString(), 0);
                }
            }
            if (snap != null) discord.punish(snap, c, v, method, used, offenseNo, history, recent);
        });
    }

    /** AdvancedBan'a dogrudan tempban/ban gonderir; tekrar suclarda sure kademeli artar. */
    private String directBan(String name, UUID id, String check) {
        int n = offenses.getInt(id.toString(), 0) + 1;
        offenses.set(id.toString(), n);
        try {
            offenses.save(offensesFile);
        } catch (IOException e) {
            plugin.getLogger().warning("offenses.yml kaydedilemedi: " + e.getMessage());
        }
        String cmd;
        if (n > permAfter) {
            cmd = cmdPerm.replace("%player%", name).replace("%reason%", directReason).replace("%check%", check);
        } else {
            String dur = directDurations[Math.min(n - 1, directDurations.length - 1)];
            cmd = cmdTemp.replace("%player%", name).replace("%duration%", dur)
                    .replace("%reason%", directReason).replace("%check%", check);
        }
        plugin.getLogger().warning("DOGRUDAN BAN (#" + n + "): " + cmd);
        log("BAN | " + name + " | #" + n + " | " + cmd);
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
        return cmd;
    }

    // --- Telemetri: /lac record <oyuncu> ---
    private final Map<UUID, StringBuffer> recBuf = new ConcurrentHashMap<>();
    private final Map<UUID, java.nio.file.Path> recPath = new ConcurrentHashMap<>();

    public boolean isRecording(UUID id) {
        return recBuf.containsKey(id);
    }

    public void rec(UUID id, String line) {
        StringBuffer sb = recBuf.get(id);
        if (sb != null) sb.append(line).append('\n');
    }

    /** @return true: kayit basladi, false: kayit durdu */
    public boolean toggleRecord(Player p) {
        UUID id = p.getUniqueId();
        if (recBuf.containsKey(id)) {
            flushRecords();
            recBuf.remove(id);
            recPath.remove(id);
            return false;
        }
        try {
            File dir = new File(plugin.getDataFolder(), "records");
            dir.mkdirs();
            String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            java.nio.file.Path path = new File(dir, p.getName() + "-" + stamp + ".csv").toPath();
            Files.writeString(path, "# M=hareket(zaman,yaw,pitch,dyaw,dpitch,x,y,z,elytra,ping) A=vurus(zaman,hedefId,oyuncuMu,mesafe,aciHatasi,hedefHizi,elytra) S=swing V=velocity\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            recPath.put(id, path);
            recBuf.put(id, new StringBuffer());
        } catch (IOException e) {
            plugin.getLogger().warning("Kayit dosyasi acilamadi: " + e.getMessage());
        }
        return recBuf.containsKey(id);
    }

    public String recordFile(UUID id) {
        java.nio.file.Path p = recPath.get(id);
        return p == null ? "-" : "plugins/LeoparAC/records/" + p.getFileName();
    }

    public void flushRecords() {
        for (Map.Entry<UUID, StringBuffer> en : recBuf.entrySet()) {
            StringBuffer sb = en.getValue();
            java.nio.file.Path path = recPath.get(en.getKey());
            if (path == null) continue;
            String text;
            synchronized (sb) {
                if (sb.length() == 0) continue;
                text = sb.toString();
                sb.setLength(0);
            }
            try {
                Files.writeString(path, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ignored) {
                // kayit yazilamazsa oyun etkilenmesin
            }
        }
    }

    public void resetOffenses(UUID id) {
        offenses.set(id.toString(), null);
        try {
            offenses.save(offensesFile);
        } catch (IOException ignored) {
            // onemsiz
        }
    }

    /** plugins/LeoparAC/leoparac-log.txt dosyasina kanit satiri ekler (asenkron). */
    public void log(String line) {
        if (!logToFile || !plugin.isEnabled()) return;
        final String text = java.time.LocalDateTime.now() + " | " + line + System.lineSeparator();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                Files.writeString(plugin.getDataFolder().toPath().resolve("leoparac-log.txt"), text,
                        StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ignored) {
                // log yazilamazsa oyun etkilenmesin
            }
        });
    }

    public void decayAll() {
        for (PlayerData d : map.values()) {
            if (d.vl.isEmpty()) continue;
            d.vl.replaceAll((k, v) -> Math.max(0.0, v - cfg.get(k)[3]));
            d.vl.values().removeIf(v -> v <= 0.0001);
        }
    }
}
