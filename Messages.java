package com.leopar.ac;

import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * plugins/LeoparAC/messages.yml: ban/kick ekranlari ve komut mesajlari.
 * Renk: klasik &c &6 ... kodlari ve HEX renk &#RRGGBB desteklenir (Minecraft 1.16+).
 * Genel yer tutucular: %discord% ve %server% (dosyanin basindaki discord ve server alanlari).
 */
public final class Messages {
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");

    private final LeoparAC plugin;
    private YamlConfiguration cfg = new YamlConfiguration();

    public Messages(LeoparAC plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        File f = new File(plugin.getDataFolder(), "messages.yml");
        if (!f.exists()) {
            try {
                plugin.saveResource("messages.yml", false);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("messages.yml pluginin icinde bulunamadi.");
            }
        }
        cfg = YamlConfiguration.loadConfiguration(f);
    }

    /** kv: ["player", "Ali", "reason", "..."] -> %player% ve %reason% degistirilir. */
    public String get(String key, String... kv) {
        return fmt(cfg.getString(key, "&c[eksik mesaj: " + key + "]"), kv);
    }

    /** Liste halindeki mesaji (ban ekrani gibi) satir satir birlestirir. */
    public String joined(String key, String... kv) {
        List<String> lines = cfg.getStringList(key);
        if (lines.isEmpty()) return get(key, kv);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(fmt(lines.get(i), kv));
        }
        return sb.toString();
    }

    public boolean bool(String key, boolean def) {
        return cfg.getBoolean(key, def);
    }

    /** "KillAura-Lerp" -> messages.yml'deki okunakli ad ("KillAura"). */
    public String checkName(String punishName) {
        return colorize(cfg.getString("check-names." + punishName, punishName));
    }

    private String fmt(String s, String... kv) {
        s = s.replace("%discord%", cfg.getString("discord", "discord.gg/ornek"))
                .replace("%server%", cfg.getString("server", "Sunucu"));
        for (int i = 0; i + 1 < kv.length; i += 2) {
            s = s.replace("%" + kv[i] + "%", kv[i + 1] == null ? "-" : kv[i + 1]);
        }
        return colorize(s);
    }

    /** &#RRGGBB -> Minecraft'in hex renk dizisine, sonra klasik & kodlari. */
    static String colorize(String s) {
        Matcher m = HEX.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            StringBuilder rep = new StringBuilder();
            rep.append(ChatColor.COLOR_CHAR).append('x');
            for (char ch : m.group(1).toCharArray()) rep.append(ChatColor.COLOR_CHAR).append(ch);
            m.appendReplacement(sb, Matcher.quoteReplacement(rep.toString()));
        }
        m.appendTail(sb);
        return ChatColor.translateAlternateColorCodes('&', sb.toString());
    }
}
