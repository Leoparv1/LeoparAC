package com.leopar.ac;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dahili ban sistemi (AdvancedBan yerine). Banlar plugins/LeoparAC/bans.yml dosyasinda saklanir,
 * giriste AsyncPlayerPreLoginEvent ile uygulanir. Ekranda cikan metinler messages.yml'den gelir.
 */
public final class BanManager implements Listener {
    public record Ban(int id, UUID uuid, String name, String reason, String check, String by, long created, long until) {
        public boolean permanent() {
            return until <= 0;
        }

        public boolean cheat() {
            return check != null && !check.isEmpty() && !check.equals("-");
        }
    }

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final LeoparAC plugin;
    private final Messages msg;
    private final File file;
    private final Map<UUID, Ban> bans = new LinkedHashMap<>();
    private int nextId = 1;

    public BanManager(LeoparAC plugin, Messages msg) {
        this.plugin = plugin;
        this.msg = msg;
        this.file = new File(plugin.getDataFolder(), "bans.yml");
        load();
    }

    // ------------------------------------------------------------ depolama

    private synchronized void load() {
        bans.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        nextId = y.getInt("next-id", 1);
        ConfigurationSection sec = y.getConfigurationSection("bans");
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                ConfigurationSection b = sec.getConfigurationSection(key);
                if (b == null) continue;
                bans.put(id, new Ban(b.getInt("id"), id, b.getString("name", "?"), b.getString("reason", ""),
                        b.getString("check", "-"), b.getString("by", "?"), b.getLong("created"), b.getLong("until")));
            } catch (IllegalArgumentException ignored) {
                // bozuk kayit
            }
        }
    }

    private synchronized void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("next-id", nextId);
        for (Ban b : bans.values()) {
            String p = "bans." + b.uuid();
            y.set(p + ".id", b.id());
            y.set(p + ".name", b.name());
            y.set(p + ".reason", b.reason());
            y.set(p + ".check", b.check());
            y.set(p + ".by", b.by());
            y.set(p + ".created", b.created());
            y.set(p + ".until", b.until());
        }
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("bans.yml kaydedilemedi: " + e.getMessage());
        }
    }

    public synchronized int count() {
        return active().size();
    }

    // ------------------------------------------------------------ ban islemleri

    /** durationMs <= 0: kalici. */
    public synchronized Ban ban(UUID uuid, String name, String reason, String check, String by, long durationMs) {
        long now = System.currentTimeMillis();
        Ban b = new Ban(nextId++, uuid, name, reason, check, by, now, durationMs <= 0 ? 0 : now + durationMs);
        bans.put(uuid, b);
        save();
        return b;
    }

    /** Aktif ban varsa dondurur; suresi dolmus olani siler. */
    public synchronized Ban get(UUID id) {
        Ban b = bans.get(id);
        if (b == null) return null;
        if (!b.permanent() && System.currentTimeMillis() >= b.until()) {
            bans.remove(id);
            save();
            return null;
        }
        return b;
    }

    public synchronized Ban findByName(String name) {
        for (Ban b : active()) {
            if (b.name().equalsIgnoreCase(name)) return b;
        }
        return null;
    }

    public synchronized Ban remove(UUID id) {
        Ban b = bans.remove(id);
        if (b != null) save();
        return b;
    }

    /** Suresi dolanlari temizleyip aktif banlari verir. */
    public synchronized List<Ban> active() {
        long now = System.currentTimeMillis();
        boolean changed = false;
        Iterator<Ban> it = bans.values().iterator();
        while (it.hasNext()) {
            Ban b = it.next();
            if (!b.permanent() && now >= b.until()) {
                it.remove();
                changed = true;
            }
        }
        if (changed) save();
        return new ArrayList<>(bans.values());
    }

    // ------------------------------------------------------------ ekranlar ve duyurular

    public String screen(Ban b) {
        long now = System.currentTimeMillis();
        String key = "ban-screen." + (b.cheat() ? "cheat-" : "manual-") + (b.permanent() ? "permanent" : "temporary");
        String perm = msg.get("words.permanent");
        return msg.joined(key,
                "player", b.name(),
                "reason", b.reason(),
                "check", b.cheat() ? msg.checkName(b.check()) : "-",
                "duration", b.permanent() ? perm : fmtDuration(b.until() - b.created()),
                "remaining", b.permanent() ? perm : fmtDuration(b.until() - now),
                "until", b.permanent() ? perm : DATE.format(Instant.ofEpochMilli(b.until())),
                "id", String.valueOf(b.id()),
                "staff", b.by());
    }

    /** Oyuncu cevrimiciyse banli ekraniyla atar (ana thread'de cagir). */
    @SuppressWarnings("deprecation")
    public void kickIfOnline(Ban b) {
        Player p = Bukkit.getPlayer(b.uuid());
        if (p != null) p.kickPlayer(screen(b));
    }

    /** Tum sunucuya ban duyurusu (messages.yml'de broadcast.enabled: false ile kapatilir). */
    @SuppressWarnings("deprecation")
    public void broadcast(Ban b) {
        if (!msg.bool("broadcast.enabled", true)) return;
        String key = b.cheat() ? (b.permanent() ? "broadcast.cheat-ban-permanent" : "broadcast.cheat-ban")
                : (b.permanent() ? "broadcast.ban" : "broadcast.tempban");
        Bukkit.broadcastMessage(msg.get(key,
                "player", b.name(),
                "reason", b.reason(),
                "check", b.cheat() ? msg.checkName(b.check()) : "-",
                "duration", b.permanent() ? msg.get("words.permanent") : fmtDuration(b.until() - b.created()),
                "staff", b.by(),
                "id", String.valueOf(b.id())));
    }

    // ------------------------------------------------------------ giriste uygulama

    @EventHandler(priority = EventPriority.LOWEST)
    @SuppressWarnings("deprecation")
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        Ban b = get(e.getUniqueId());
        if (b != null) e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, screen(b));
    }

    // ------------------------------------------------------------ sure yardimcilari

    /** "30m", "2h", "1d12h", "7d", "perm". Donus: ms, 0 = kalici, -1 = gecersiz. */
    public static long parseDuration(String s) {
        if (s == null) return -1;
        s = s.toLowerCase(Locale.ROOT).trim();
        if (s.equals("perm") || s.equals("permanent") || s.equals("kalici") || s.equals("kalıcı")) return 0;
        Matcher m = Pattern.compile("(\\d{1,5})([smhdw])").matcher(s);
        long total = 0;
        int end = 0;
        while (m.find()) {
            if (m.start() != end) return -1;
            end = m.end();
            long n = Long.parseLong(m.group(1));
            switch (m.group(2)) {
                case "s" -> total += n * 1000L;
                case "m" -> total += n * 60_000L;
                case "h" -> total += n * 3_600_000L;
                case "d" -> total += n * 86_400_000L;
                default -> total += n * 7 * 86_400_000L;
            }
        }
        if (end == 0 || end != s.length() || total <= 0) return -1;
        return total;
    }

    public static String fmtDate(long ms) {
        return DATE.format(Instant.ofEpochMilli(ms));
    }

    public static String fmtDuration(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        long d = s / 86400;
        long h = (s % 86400) / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append(" gün ");
        if (h > 0) sb.append(h).append(" saat ");
        if (m > 0) sb.append(m).append(" dk ");
        if (d == 0 && h == 0 && (sec > 0 || m == 0)) sb.append(sec).append(" sn");
        return sb.toString().trim();
    }
}
