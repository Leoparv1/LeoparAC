package com.leopar.ac;

import org.bukkit.ChatColor;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.List;

/** plugins/LeoparAC/messages.yml: ban/kick ekranlari ve komut mesajlari. */
public final class Messages {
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
        return ChatColor.translateAlternateColorCodes('&', cfg.getString("check-names." + punishName, punishName));
    }

    private static String fmt(String s, String... kv) {
        for (int i = 0; i + 1 < kv.length; i += 2) {
            s = s.replace("%" + kv[i] + "%", kv[i + 1] == null ? "-" : kv[i + 1]);
        }
        return ChatColor.translateAlternateColorCodes('&', s);
    }
}
