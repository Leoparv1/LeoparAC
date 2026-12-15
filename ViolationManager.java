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
import java.util.ArrayList;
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
    public String punishMethod = "internal";
    public boolean correlation = false;

    // otomatik susturma: bir check kisa surede cok FARKLI oyuncuyu isaretlerse yanlis pozitiftir
    public boolean autoMute = true;
    public int autoMutePlayers = 8;
    public long autoMuteWindowMs = 600000;
    public long autoMuteDurationMs = 1800000;
    public int pingJitterLimit = 120;

    // kanit puani sistemi
    public double banScore = 1.0;
    public double reportScore = 0.6;
    public double minStrongPower = 0.6;
    public double powerCap = 1.5;
    public double wStrong = 1.0;
    public double wMedium = 0.7;
    public double wWeak = 0.35;
    public long confirmMs = 4000;
    public int maxBansPerHour = 5;

    // ban efekti
    public boolean banEffect = true;
    public double banEffectLaunch = 2.0;
    public int banEffectTicks = 22;
    public boolean banEffectTitle = true;
    public boolean banEffectSound = true;

    // dahili ban sistemi: otomatik ban merdiveni (1. ban, 2. ban...)
    public String[] ladder = {"1d", "3d", "7d", "30d"};
    public int ladderPermAfter = 4;

    // anti auto-totem (ban atmaz, sadece uyarir)
    public boolean antiTotem = true;
    public long totemReactMs = 110;
    public int totemTrigger = 2;
    public long totemBlockMs = 30000;
    public boolean totemNotifyStaff = false;

    private Messages messages;
    private BanManager bans;

    private record Applied(int offense, String desc) {}
    private final java.util.ArrayDeque<Long> banTimes = new java.util.ArrayDeque<>();
    private long lastRateWarn;
    private final EnumMap<Check, Map<UUID, Long>> flaggers = new EnumMap<>(Check.class);
    private final EnumMap<Check, Long> mutedUntil = new EnumMap<>(Check.class);
    private final EnumMap<Check, Integer> alertTotals = new EnumMap<>(Check.class);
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
    public double speedMax = 0.85;
    public double speedGroundMax = 0.45;   // yerde 8 tick ORTALAMA hiz siniri
    public double timerMaxRate = 24.5;
    public boolean brandWatch = true;
    public java.util.List<String> suspiciousBrands = new java.util.ArrayList<>(java.util.List.of(
            "wurst", "meteor", "liquidbounce", "aristois", "impact", "bleachhack", "future", "vape", "rise",
            "novoline", "sigma", "astolfo", "huzuni", "salhack", "rusherhack", "kami", "lambda"));
    public int flyStreak = 6;
    public double[] lerpFactors = {0.55};
    public double lerpMaxTurn = 28.0;
    public int lerpStreak = 7;

    public ViolationManager(LeoparAC plugin) {
        this.plugin = plugin;
        reload();
        offensesFile = new File(plugin.getDataFolder(), "offenses.yml");
        offenses = YamlConfiguration.loadConfiguration(offensesFile);
        discord = new DiscordLogger(plugin);
        messages = new Messages(plugin);
        bans = new BanManager(plugin, messages);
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
        punishMethod = c.getString("punish-method", "internal").toLowerCase(Locale.ROOT);
        correlation = c.getBoolean("correlation", false);
        autoMute = c.getBoolean("auto-mute.enabled", true);
        autoMutePlayers = c.getInt("auto-mute.players", 8);
        autoMuteWindowMs = (long) (c.getDouble("auto-mute.window-minutes", 10) * 60000);
        autoMuteDurationMs = (long) (c.getDouble("auto-mute.mute-minutes", 30) * 60000);
        pingJitterLimit = c.getInt("ping-jitter-limit", 120);
        banScore = c.getDouble("evidence.ban-score", 1.0);
        reportScore = c.getDouble("evidence.report-score", 0.6);
        minStrongPower = c.getDouble("evidence.min-reliable-power", 0.6);
        powerCap = c.getDouble("evidence.power-cap", 1.5);
        wStrong = c.getDouble("evidence.weights.strong", 1.0);
        wMedium = c.getDouble("evidence.weights.medium", 0.7);
        wWeak = c.getDouble("evidence.weights.weak", 0.35);
        confirmMs = (long) (c.getDouble("evidence.confirm-seconds", 4) * 1000);
        maxBansPerHour = c.getInt("evidence.max-bans-per-hour", 5);
        List<String> lad = c.getStringList("punishments.ladder");
        ladder = lad.isEmpty() ? new String[]{"1d", "3d", "7d", "30d"} : lad.toArray(new String[0]);
        ladderPermAfter = c.getInt("punishments.permanent-after", 4);
        antiTotem = c.getBoolean("anti-totem.enabled", true);
        totemReactMs = c.getLong("anti-totem.react-threshold-ms", 110);
        totemTrigger = c.getInt("anti-totem.trigger-after", 2);
        totemBlockMs = (long) (c.getDouble("anti-totem.block-seconds", 30) * 1000);
        totemNotifyStaff = c.getBoolean("anti-totem.notify-staff", false);
        if (messages != null) messages.reload();
        banEffect = c.getBoolean("ban-effect.enabled", true);
        banEffectLaunch = c.getDouble("ban-effect.launch-speed", 2.0);
        banEffectTicks = c.getInt("ban-effect.duration-ticks", 22);
        banEffectTitle = c.getBoolean("ban-effect.title", true);
        banEffectSound = c.getBoolean("ban-effect.sound", true);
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
        speedMax = c.getDouble(s + "speed-max", 0.85);
        speedGroundMax = c.getDouble(s + "speed-ground-avg", 0.45);
        timerMaxRate = c.getDouble(s + "timer-max-rate", 24.5);
        brandWatch = c.getBoolean("brand-watch.enabled", true);
        List<String> sb = c.getStringList("brand-watch.suspicious");
        if (!sb.isEmpty()) suspiciousBrands = new ArrayList<>(sb);
        flyStreak = c.getInt(s + "fly-streak", 6);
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
                    c.getBoolean(k + "punish", ch.punishable) ? 1 : 0,
                    c.getBoolean(k + "discord", true) ? 1 : 0
            });
        }
        if (discord != null) discord.reload();
    }

    private void noteFlagger(Check c, Player p) {
        long now = System.currentTimeMillis();
        alertTotals.merge(c, 1, Integer::sum);
        Map<UUID, Long> m = flaggers.computeIfAbsent(c, k -> new java.util.HashMap<>());
        m.put(p.getUniqueId(), now);
        m.values().removeIf(t -> now - t > autoMuteWindowMs);
        if (autoMute && m.size() >= autoMutePlayers && !mutedUntil.containsKey(c)) {
            mutedUntil.put(c, now + autoMuteDurationMs);
            String msg = String.format(Locale.ROOT,
                    "%s son %d dk'da %d FARKLI oyuncuyu isaretledi (yanlis pozitif suphesi). Check %d dk susturuldu: uyari ve ceza kapali. "
                            + "Esigini ayarla ya da /lac unmute yaz.",
                    c.punishName, autoMuteWindowMs / 60000, m.size(), autoMuteDurationMs / 60000);
            plugin.getLogger().warning(msg);
            log("MUTE | " + c.punishName + " | " + m.size() + " oyuncu");
            discord.status(msg);
            String chat = ChatColor.translateAlternateColorCodes('&', prefix + "&e" + msg);
            for (Player s : Bukkit.getOnlinePlayers()) {
                if (s.hasPermission("leoparac.alerts") && !alertsOff.contains(s.getUniqueId())) s.sendMessage(chat);
            }
        }
    }

    /** Her check icin uyari sayisi ve son dakikalardaki FARKLI oyuncu sayisi (cok oyuncu = yanlis pozitif belirtisi). */
    public List<String> statsLines() {
        List<String> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Check c : Check.values()) {
            int total = alertTotals.getOrDefault(c, 0);
            Map<UUID, Long> m = flaggers.get(c);
            int recent = 0;
            if (m != null) {
                m.values().removeIf(t -> now - t > autoMuteWindowMs);
                recent = m.size();
            }
            Long mu = mutedUntil.get(c);
            boolean muted = mu != null && now < mu;
            if (total == 0 && !muted) continue;
            out.add(String.format(Locale.ROOT, "%s: %d uyari | son %d dk'da %d farkli oyuncu%s",
                    c.punishName, total, autoMuteWindowMs / 60000, recent, muted ? " | SUSTURULDU" : ""));
        }
        return out;
    }

    public void unmuteAll() {
        mutedUntil.clear();
        flaggers.clear();
        banTimes.clear();
    }

    public LeoparAC plugin() {
        return plugin;
    }

    public Messages messages() {
        return messages;
    }

    public BanManager bans() {
        return bans;
    }

    /** Yetkililere (leoparac.alerts) bilgi mesaji. */
    public void notifyStaff(String text) {
        String chat = ChatColor.translateAlternateColorCodes('&', prefix + text);
        for (Player s : Bukkit.getOnlinePlayers()) {
            if (s.hasPermission("leoparac.alerts") && !alertsOff.contains(s.getUniqueId())) s.sendMessage(chat);
        }
        Bukkit.getConsoleSender().sendMessage(chat);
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
        if (now < d.unstableUntil) return false;   // ping dalgalanmasi: olcumler guvenilmez
        return tps >= minTps;
    }

    public boolean enabled(Check c) {
        return cfg.get(c)[0] != 0;
    }

    private double weight(Check.Tier t) {
        return switch (t) {
            case STRONG -> wStrong;
            case MEDIUM -> wMedium;
            case WEAK -> wWeak;
        };
    }

    /** Oyuncunun toplam kanit puani: her check icin (VL / ceza esigi, en fazla powerCap) x seviye agirligi. */
    public double evidenceScore(PlayerData d) {
        double score = 0;
        for (Map.Entry<Check, Double> en : d.vl.entrySet()) {
            double pun = Math.max(1.0, cfg.get(en.getKey())[2]);
            score += weight(en.getKey().tier) * Math.min(powerCap, en.getValue() / pun);
        }
        return score;
    }

    /** /lac vl icin: her checkin katkisi. */
    public List<String> evidenceLines(PlayerData d) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<Check, Double> en : d.vl.entrySet()) {
            Check k = en.getKey();
            double pun = Math.max(1.0, cfg.get(k)[2]);
            double power = Math.min(powerCap, en.getValue() / pun);
            out.add(String.format(Locale.ROOT, "%s [%s] VL %.1f/%.0f -> %.2f", k.punishName, k.tier.name(),
                    en.getValue(), pun, weight(k.tier) * power));
        }
        return out;
    }

    public void flag(Player p, Check c, double add, String info) {
        double[] cs = cfg.get(c);
        if (cs[0] == 0) return;
        Long mu = mutedUntil.get(c);
        if (mu != null) {
            if (System.currentTimeMillis() < mu) return;   // otomatik susturulmus check
            mutedUntil.remove(c);
            flaggers.remove(c);
        }
        PlayerData d = data(p);
        double v = d.vl.merge(c, add, Double::sum);
        if (debug) {
            plugin.getLogger().info(String.format(Locale.ROOT, "[debug] %s %s +%.2f = %.2f (%s)", p.getName(), c.punishName, add, v, info));
        }
        if (c == Check.AIM_LERP || c == Check.ELYTRA_TRACK || c == Check.ELYTRA_AIM) {
            d.cancelUntil = System.currentTimeMillis() + 3000;   // supheli oyuncunun vuruslari iptal edilir
        }

        // --- kanit degerlendirmesi: tek bir zayif check ASLA uyari/ban uretmez
        double score = 0;
        double reliable = 0;          // MEDIUM/STRONG checklerin en yuksek gucu
        Check primary = c;
        double bestContrib = 0;
        for (Map.Entry<Check, Double> en : d.vl.entrySet()) {
            Check k = en.getKey();
            double pun = Math.max(1.0, cfg.get(k)[2]);
            double power = Math.min(powerCap, en.getValue() / pun);
            double contrib = weight(k.tier) * power;
            score += contrib;
            if (k.tier != Check.Tier.WEAK) reliable = Math.max(reliable, power);
            if (contrib > bestContrib) {
                bestContrib = contrib;
                primary = k;
            }
        }

        boolean report = (c.tier != Check.Tier.WEAK && v >= cs[1]) || (score >= reportScore && reliable >= 0.3);
        if (report) {
            alert(p, c, d, v, info + String.format(Locale.ROOT, " | kanit=%.2f", score));
        }
        if (mutedUntil.containsKey(c)) return;   // alert() check'i otomatik susturduysa ceza verilmez

        if (score >= banScore && reliable >= minStrongPower) {
            // ikinci onay: kanit, confirmMs sonra hala yeterliyse ceza
            long now = System.currentTimeMillis();
            if (d.banFirst == 0 || now - d.banFirst > 60000) {
                d.banFirst = now;
                return;
            }
            if (now - d.banFirst >= confirmMs) {
                d.banFirst = 0;
                punish(p, primary, d, d.vl.getOrDefault(primary, v), cfg.get(primary)[4] != 0, score);
            }
        }
    }

    private void alert(Player p, Check c, PlayerData d, double v, String info) {
        long now = System.currentTimeMillis();
        Long last = d.lastAlert.get(c);
        if (last != null && now - last < 1000) return;
        d.lastAlert.put(c, now);
        noteFlagger(c, p);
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
        if (cfg.get(c)[5] != 0 && discord.wantsAlert(p.getUniqueId(), c)) {
            discord.alert(discord.snap(p, d), c, v, cfg.get(c)[2], info);
        }
    }

    private void punish(Player p, Check c, PlayerData d, double v, boolean punishable, double score) {
        long now = System.currentTimeMillis();
        if (now - d.lastPunish < punishCooldownMs) return;
        d.lastPunish = now;

        if (!punishMode || !punishable) {
            String why = !punishMode ? "pasif mod" : "punish:false";
            plugin.getLogger().warning(String.format(Locale.ROOT,
                    "BAN OLURDU (%s): %s -> %s (VL %.1f, kanit %.2f)", why, p.getName(), c.punishName, v, score));
            log(String.format(Locale.ROOT, "WOULD-BAN | %s | %s | VL %.1f | kanit %.2f | %s", p.getName(), c.punishName, v, score, why));
            if (discord.isEnabled()) {
                discord.punish(discord.snap(p, d), c, v, why, "-", 0,
                        String.format(Locale.ROOT, "KANIT PUANI: %.2f\n", score) + vlSummary(d),
                        String.join("\n", d.recentAlerts), false);
            }
            d.vl.clear();
            return;
        }

        // toplu yanlis ban emniyeti: saatte en fazla maxBansPerHour otomatik ban
        banTimes.removeIf(t -> now - t > 3600000L);
        if (banTimes.size() >= maxBansPerHour) {
            if (now - lastRateWarn > 600000L) {
                lastRateWarn = now;
                String msg = "Son 1 saatte " + banTimes.size() + " otomatik ban atildi (sinir " + maxBansPerHour
                        + "). Anormal yogunluk: yeni otomatik banlar DURDURULDU. Kontrol edip /lac unmute yaz.";
                plugin.getLogger().warning(msg);
                log("RATE-LIMIT | " + msg);
                discord.status(msg);
                String chat = ChatColor.translateAlternateColorCodes('&', prefix + "&c" + msg);
                for (Player s : Bukkit.getOnlinePlayers()) {
                    if (s.hasPermission("leoparac.alerts") && !alertsOff.contains(s.getUniqueId())) s.sendMessage(chat);
                }
            }
            return;
        }
        banTimes.addLast(now);

        final String history = String.format(Locale.ROOT, "KANIT PUANI: %.2f\n", score) + vlSummary(d);   // temizlemeden once
        final String recent = String.join("\n", d.recentAlerts);
        final DiscordLogger.Snap snap = discord.isEnabled() ? discord.snap(p, d) : null;
        d.vl.clear();
        final String name = p.getName();
        final UUID id = p.getUniqueId();
        final String check = c.punishName;
        final String vlText = String.format(Locale.ROOT, "%.1f", v);
        plugin.getLogger().warning("CEZA: " + name + " -> " + check + " (VL " + vlText + ")");
        log("PUNISH | " + name + " | " + check + " | VL " + vlText);

        final Runnable action = () -> {
            if (punishMethod.equals("internal")) {
                Applied ap = internalBan(name, id, c);
                if (snap != null) discord.punish(snap, c, v, "dahili ban sistemi", ap.desc(), ap.offense(), history, recent, true);
                return;
            }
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
            if (snap != null) discord.punish(snap, c, v, method, used, offenseNo, history, recent, true);
        };
        if (banEffect && p.isOnline()) {
            Bukkit.getScheduler().runTask(plugin, () -> BanEffect.play(plugin, this, p, action));
        } else {
            Bukkit.getScheduler().runTask(plugin, action);
        }
    }

    /** Dahili ban: merdiven (1d, 3d, 7d, 30d, kalici) + ban ekrani + duyuru. Ana thread'de cagrilir. */
    private Applied internalBan(String name, UUID id, Check c) {
        int n = offenses.getInt(id.toString(), 0) + 1;
        offenses.set(id.toString(), n);
        try {
            offenses.save(offensesFile);
        } catch (IOException e) {
            plugin.getLogger().warning("offenses.yml kaydedilemedi: " + e.getMessage());
        }
        long dur;
        String durText;
        if (n > ladderPermAfter) {
            dur = 0;
            durText = "kalici";
        } else {
            durText = ladder[Math.min(n - 1, ladder.length - 1)];
            dur = BanManager.parseDuration(durText);
            if (dur <= 0) {
                dur = 86_400_000L;
                durText = "1d";
            }
        }
        BanManager.Ban b = bans.ban(id, name, "Hile: " + c.punishName, c.punishName, "LeoparAC", dur);
        bans.kickIfOnline(b);
        bans.broadcast(b);
        plugin.getLogger().warning("DAHILI BAN (#" + n + "): " + name + " -> " + c.punishName + " | " + durText);
        log("BAN | " + name + " | dahili #" + n + " | " + durText + " | " + c.punishName);
        return new Applied(n, "dahili ban #" + n + ": " + durText);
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
