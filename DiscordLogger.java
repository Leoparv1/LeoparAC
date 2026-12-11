package com.leopar.ac;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Discord webhook'una detayli oyuncu loglari gonderir. Tum ag islemleri asenkron thread'de yapilir,
 * ana sunucu thread'i hicbir zaman beklemez. Mesajlar kuyruga alinir ve Discord limitine uygun
 * toplu gonderilir.
 */
public final class DiscordLogger {
    /** Ana thread'de alinan oyuncu goruntusu (embed daha sonra baska thread'de olusturulur). */
    public record Snap(String name, String uuid, int ping, String gamemode, String world, String xyz,
                       String look, String speed, String item, String state, String tps, String ip) {}

    private record Item(String embed, String content, int len, int tries) {}

    private final LeoparAC plugin;
    private final ConcurrentLinkedDeque<Item> queue = new ConcurrentLinkedDeque<>();
    private final ConcurrentHashMap<String, Long> lastAlert = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> suppressed = new ConcurrentHashMap<>();
    private volatile HttpClient http;
    private volatile long pauseUntil;
    private volatile long lastWarn;

    private volatile boolean enabled;
    private volatile boolean evAlerts = true;
    private volatile boolean evPunish = true;
    private volatile boolean evJoinQuit;
    private volatile boolean evStatus = true;
    private volatile boolean includeIp;
    private volatile long alertIntervalMs = 15000;
    private volatile String url = "";
    private volatile String username = "LeoparAC";
    private volatile String avatar = "";
    private volatile String serverName = "Sunucu";
    private volatile String roleId = "";

    public DiscordLogger(LeoparAC plugin) {
        this.plugin = plugin;
        reload();
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::flush, 30L, 30L);
    }

    public void reload() {
        File f = new File(plugin.getDataFolder(), "discord.yml");
        if (!f.exists()) {
            try {
                plugin.saveResource("discord.yml", false);
            } catch (IllegalArgumentException e) {
                enabled = false;
                warn("discord.yml pluginin icinde bulunamadi; Discord loglari kapali.");
                return;
            }
        }
        YamlConfiguration c = YamlConfiguration.loadConfiguration(f);

        String u = c.getString("webhook-url", "").trim();
        boolean want = c.getBoolean("enabled", false);
        boolean valid = validUrl(u);
        if (want && !valid) warn("discord.yml: webhook-url bos ya da gecersiz, Discord loglari kapali.");
        url = u;
        enabled = want && valid;

        username = c.getString("username", "LeoparAC");
        avatar = c.getString("avatar-url", "");
        serverName = c.getString("server-name", "Sunucu");
        roleId = c.getString("ping-role-id", "").trim().replaceAll("[^0-9]", "");
        evAlerts = c.getBoolean("events.alerts", true);
        evPunish = c.getBoolean("events.punishments", true);
        evJoinQuit = c.getBoolean("events.join-quit", false);
        evStatus = c.getBoolean("events.server-status", true);
        alertIntervalMs = (long) (c.getDouble("alert-interval-seconds", 15) * 1000);
        includeIp = c.getBoolean("include-ip", false);
    }

    /** Sadece discord.com / discordapp.com webhook adresleri kabul edilir. */
    private static boolean validUrl(String u) {
        if (u == null || !u.startsWith("https://")) return false;
        try {
            URI uri = URI.create(u);
            String h = uri.getHost();
            if (h == null) return false;
            boolean host = h.equals("discord.com") || h.endsWith(".discord.com")
                    || h.equals("discordapp.com") || h.endsWith(".discordapp.com");
            String path = uri.getPath();
            return host && path != null && path.startsWith("/api/webhooks/");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    // ------------------------------------------------------------------ olaylar

    /** Bu uyari Discord'a gitmeli mi? (acik mi, spam sinirina takildi mi) */
    public boolean wantsAlert(UUID id, Check c) {
        if (!enabled || !evAlerts) return false;
        String key = id + ":" + c.id;
        long now = System.currentTimeMillis();
        Long last = lastAlert.get(key);
        if (last != null && now - last < alertIntervalMs) {
            suppressed.merge(key, 1, Integer::sum);
            return false;
        }
        lastAlert.put(key, now);
        if (lastAlert.size() > 2000) {
            lastAlert.clear();
            suppressed.clear();
        }
        return true;
    }

    public Snap snap(Player p, PlayerData d) {
        Location l = p.getLocation();
        String ip = "-";
        if (includeIp && p.getAddress() != null && p.getAddress().getAddress() != null) {
            ip = p.getAddress().getAddress().getHostAddress();
        }
        double tps = Bukkit.getTPS()[0];
        return new Snap(
                p.getName(),
                p.getUniqueId().toString(),
                p.getPing(),
                p.getGameMode().name(),
                l.getWorld() == null ? "-" : l.getWorld().getName(),
                String.format(Locale.ROOT, "%.1f / %.1f / %.1f", l.getX(), l.getY(), l.getZ()),
                String.format(Locale.ROOT, "yaw %.1f / pitch %.1f", l.getYaw(), l.getPitch()),
                String.format(Locale.ROOT, "%.2f b/t (dikey %.2f)", d.hSpeed, d.ySpeed),
                p.getInventory().getItemInMainHand().getType().name(),
                (p.isGliding() ? "elytra " : "") + (p.isSprinting() ? "kosuyor " : "") + (p.isSneaking() ? "egiliyor " : "")
                        + (p.isOnGround() ? "yerde" : "havada"),
                String.format(Locale.ROOT, "%.1f", Math.min(20.0, tps)),
                ip);
    }

    public void alert(Snap s, Check c, double vl, double punishVl, String info) {
        List<String[]> f = baseFields(s);
        f.add(0, fld("Check", "`" + c.punishName + "`", true));
        f.add(1, fld("VL", String.format(Locale.ROOT, "%.1f / %.1f", vl, punishVl), true));
        f.add(2, fld("Oyuncu", "`" + s.name() + "`", true));
        Integer sup = suppressed.remove(s.uuid() + ":" + c.id);
        String desc = info + (sup == null ? "" : "\n(+" + sup + " benzer uyari son " + (alertIntervalMs / 1000) + " sn'de bastirildi)");
        enqueue(embed("Uyari: " + c.punishName + " - " + s.name(), 0xF39C12, desc, f), "", false);
    }

    public void punish(Snap s, Check c, double vl, String method, String command, int offenseNo,
                       String history, String recent, boolean applied) {
        if (!enabled || !evPunish) return;
        List<String[]> f = new ArrayList<>();
        f.add(fld("Oyuncu", "`" + s.name() + "`", true));
        f.add(fld("Sebep", "`" + c.punishName + "`", true));
        f.add(fld("VL", String.format(Locale.ROOT, "%.1f", vl), true));
        f.add(fld("Yontem", method + (offenseNo > 0 ? " (dogrudan ban #" + offenseNo + ")" : ""), true));
        f.add(fld("Calisan komut", "`" + command + "`", false));
        f.addAll(baseFields(s));
        f.add(fld("Ihlal gecmisi (ban aninda)", history.isEmpty() ? "-" : "```" + history + "```", false));
        f.add(fld("Son uyarilar", recent.isEmpty() ? "-" : "```" + recent + "```", false));
        String content = roleId.isEmpty() ? "" : "<@&" + roleId + ">";
        if (applied) {
            enqueue(embed("BAN: " + s.name() + " - " + c.punishName, 0xE74C3C,
                    "Oyuncuya ceza komutu calistirildi.", f), content, true);
        } else {
            enqueue(embed("BAN OLURDU (ceza uygulanmadi): " + s.name() + " - " + c.punishName, 0xF39C12,
                    "Kanit esigi asildi ama ceza uygulanmadi (" + method + ").", f), "", true);
        }
    }

    public void join(Snap s) {
        if (!enabled || !evJoinQuit) return;
        List<String[]> f = new ArrayList<>();
        f.add(fld("Oyuncu", "`" + s.name() + "`", true));
        f.add(fld("Ping", s.ping() + " ms", true));
        f.add(fld("Dunya", s.world(), true));
        f.add(fld("UUID", "`" + s.uuid() + "`", false));
        if (includeIp) f.add(fld("IP", s.ip(), true));
        enqueue(embed("Giris: " + s.name(), 0x2ECC71, "", f), "", false);
    }

    public void quit(Snap s, long sessionMs, int alerts, String vlSummary) {
        if (!enabled || !evJoinQuit) return;
        List<String[]> f = new ArrayList<>();
        f.add(fld("Oyuncu", "`" + s.name() + "`", true));
        f.add(fld("Oturum suresi", fmtDuration(sessionMs), true));
        f.add(fld("Uyari sayisi", String.valueOf(alerts), true));
        f.add(fld("Aktif ihlaller", vlSummary.isEmpty() ? "-" : "```" + vlSummary + "```", false));
        enqueue(embed("Cikis: " + s.name(), 0x95A5A6, "", f), "", false);
    }

    public void status(String text) {
        if (!enabled || !evStatus) return;
        enqueue(embed("LeoparAC", 0x3498DB, text, new ArrayList<>()), "", false);
    }

    /** /lac discord test */
    public boolean test(String by) {
        if (!enabled) return false;
        enqueue(embed("Test mesaji", 0x2ECC71, "Discord baglantisi calisiyor. Gonderen: " + by, new ArrayList<>()), "", true);
        return true;
    }

    // ------------------------------------------------------------------ embed

    private List<String[]> baseFields(Snap s) {
        List<String[]> f = new ArrayList<>();
        f.add(fld("Ping", s.ping() + " ms", true));
        f.add(fld("Mod", s.gamemode(), true));
        f.add(fld("TPS", s.tps(), true));
        f.add(fld("Konum", s.world() + " " + s.xyz(), false));
        f.add(fld("Bakis", s.look(), true));
        f.add(fld("Hiz", s.speed(), true));
        f.add(fld("Durum", s.state(), true));
        f.add(fld("Elindeki esya", s.item(), true));
        f.add(fld("UUID", "`" + s.uuid() + "`", false));
        if (includeIp) f.add(fld("IP", s.ip(), true));
        return f;
    }

    private static String[] fld(String name, String value, boolean inline) {
        return new String[]{name, value, inline ? "1" : "0"};
    }

    private String embed(String title, int color, String desc, List<String[]> fields) {
        StringBuilder sb = new StringBuilder(768);
        sb.append("{\"title\":\"").append(esc(cut(title, 250))).append("\",\"color\":").append(color);
        if (desc != null && !desc.isEmpty()) sb.append(",\"description\":\"").append(esc(cut(desc, 3500))).append('"');
        sb.append(",\"timestamp\":\"").append(Instant.now()).append('"');
        if (!fields.isEmpty()) {
            sb.append(",\"fields\":[");
            int n = 0;
            for (String[] f : fields) {
                if (n >= 25) break;
                if (n++ > 0) sb.append(',');
                String v = f[1] == null || f[1].isEmpty() ? "-" : f[1];
                sb.append("{\"name\":\"").append(esc(cut(f[0], 250))).append("\",\"value\":\"")
                        .append(esc(cut(v, 1000))).append("\",\"inline\":").append("1".equals(f[2])).append('}');
            }
            sb.append(']');
        }
        sb.append(",\"footer\":{\"text\":\"").append(esc(cut("LeoparAC | " + serverName, 1900))).append("\"}}");
        return sb.toString();
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    private static String esc(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (ch < 0x20) sb.append(String.format("\\u%04x", (int) ch));
                    else sb.append(ch);
                }
            }
        }
        return sb.toString();
    }

    private static String fmtDuration(long ms) {
        long s = ms / 1000;
        return String.format(Locale.ROOT, "%dsa %ddk %dsn", s / 3600, (s % 3600) / 60, s % 60);
    }

    // ------------------------------------------------------------------ kuyruk ve gonderim

    private void enqueue(String embedJson, String content, boolean important) {
        if (!enabled) return;
        if (!important && queue.size() > 60) return;      // asiri yukte onemsiz uyarilar dusurulur
        queue.addLast(new Item(embedJson, content, embedJson.length(), 0));
    }

    /** Asenkron thread'de calisir: kuyruktan en fazla 10 embed alip tek istekte gonderir. */
    public void flush() {
        if (!enabled || System.currentTimeMillis() < pauseUntil) return;
        List<Item> batch = new ArrayList<>();
        int chars = 0;
        Item it;
        while (batch.size() < 10 && (it = queue.peekFirst()) != null) {
            if (!batch.isEmpty() && chars + it.len() > 5500) break;
            queue.pollFirst();
            batch.add(it);
            chars += it.len();
        }
        if (!batch.isEmpty()) send(batch);
    }

    /** Plugin kapanirken kalan mesajlari gondermeyi dener. */
    public void shutdown() {
        for (int i = 0; i < 4 && !queue.isEmpty(); i++) {
            pauseUntil = 0;
            flush();
        }
    }

    private void send(List<Item> batch) {
        StringBuilder content = new StringBuilder();
        for (Item it : batch) {
            if (!it.content().isEmpty() && content.indexOf(it.content()) < 0) content.append(it.content()).append(' ');
        }
        StringBuilder sb = new StringBuilder(2048);
        sb.append("{\"username\":\"").append(esc(cut(username, 80))).append('"');
        if (!avatar.isEmpty()) sb.append(",\"avatar_url\":\"").append(esc(avatar)).append('"');
        if (content.length() > 0) sb.append(",\"content\":\"").append(esc(content.toString().trim())).append('"');
        sb.append(",\"allowed_mentions\":{\"parse\":[]");
        if (content.length() > 0 && !roleId.isEmpty()) sb.append(",\"roles\":[\"").append(roleId).append("\"]");
        sb.append("},\"embeds\":[");
        for (int i = 0; i < batch.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(batch.get(i).embed());
        }
        sb.append("]}");

        try {
            if (http == null) {
                http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
            }
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "LeoparAC")
                    .POST(HttpRequest.BodyPublishers.ofString(sb.toString(), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            int code = resp.statusCode();
            if (code >= 200 && code < 300) return;

            if (code == 429) {
                double sec = 2.0;
                try {
                    sec = Double.parseDouble(resp.headers().firstValue("Retry-After").orElse("2"));
                } catch (NumberFormatException ignored) {
                    // varsayilan bekleme
                }
                pauseUntil = System.currentTimeMillis() + (long) (sec * 1000) + 500;
                requeue(batch);
            } else if (code == 401 || code == 403 || code == 404) {
                enabled = false;
                warn("Discord webhook reddedildi (HTTP " + code + "). Webhook silinmis olabilir; discord.yml'i guncelle.");
            } else {
                requeue(batch);
                warn("Discord HTTP " + code + " dondu, tekrar denenecek.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            requeue(batch);
            warn("Discord'a gonderilemedi: " + e.getClass().getSimpleName());
        }
    }

    private void requeue(List<Item> batch) {
        for (int i = batch.size() - 1; i >= 0; i--) {
            Item it = batch.get(i);
            if (it.tries() < 3) queue.addFirst(new Item(it.embed(), it.content(), it.len(), it.tries() + 1));
        }
    }

    private void warn(String msg) {
        long now = System.currentTimeMillis();
        if (now - lastWarn < 60000) return;
        lastWarn = now;
        plugin.getLogger().warning(msg);
    }
}
