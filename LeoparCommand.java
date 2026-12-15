package com.leopar.ac;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class LeoparCommand implements CommandExecutor, TabCompleter {
    private static final String[] SUBS = {"ban", "tempban", "unban", "kick", "banlist", "baninfo", "alerts", "vl", "reset",
            "record", "discord", "stats", "unmute", "effect", "preview", "reload", "status"};

    private record Target(UUID uuid, String name, Player online) {}

    private final LeoparAC plugin;
    private final ViolationManager vm;

    public LeoparCommand(LeoparAC plugin, ViolationManager vm) {
        this.plugin = plugin;
        this.vm = vm;
    }

    private static String c(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    private Messages m() {
        return vm.messages();
    }

    private static boolean can(CommandSender s, String perm) {
        return s.hasPermission("leoparac.admin") || s.hasPermission(perm);
    }

    private Target resolve(String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p != null) return new Target(p.getUniqueId(), p.getName(), p);
        OfflinePlayer op = Bukkit.getOfflinePlayerIfCached(name);
        if (op != null && op.getName() != null) return new Target(op.getUniqueId(), op.getName(), null);
        return null;
    }

    private static String reasonFrom(String[] a, int from, String def) {
        return a.length > from ? String.join(" ", Arrays.copyOfRange(a, from, a.length)) : def;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (a.length == 0) {
            s.sendMessage(c("&cLeoparAC &7komutlari: &f" + String.join(" | ", SUBS)));
            return true;
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "ban", "tempban", "unban", "banlist", "baninfo" -> {
                if (!can(s, "leoparac.ban")) {
                    s.sendMessage(m().get("commands.no-permission"));
                    return true;
                }
                handleBan(s, sub, a);
            }
            case "kick" -> {
                if (!can(s, "leoparac.kick")) {
                    s.sendMessage(m().get("commands.no-permission"));
                    return true;
                }
                handleKick(s, a);
            }
            case "alerts" -> {
                if (!can(s, "leoparac.alerts")) {
                    s.sendMessage(m().get("commands.no-permission"));
                    return true;
                }
                if (!(s instanceof Player p)) {
                    s.sendMessage("Sadece oyuncular kullanabilir.");
                    return true;
                }
                boolean on = vm.toggleAlerts(p.getUniqueId());
                s.sendMessage(c("&cLeoparAC &7uyarilar: " + (on ? "&aacik" : "&ckapali")));
            }
            default -> {
                if (!s.hasPermission("leoparac.admin")) {
                    s.sendMessage(m().get("commands.no-permission"));
                    return true;
                }
                handleAdmin(s, sub, a);
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ ban / unban / kick

    private void handleBan(CommandSender s, String sub, String[] a) {
        Messages m = m();
        BanManager bm = vm.bans();
        switch (sub) {
            case "ban" -> {
                if (a.length < 2) {
                    s.sendMessage(m.get("commands.usage-ban"));
                    return;
                }
                doBan(s, a[1], 0, reasonFrom(a, 2, ChatColor.stripColor(m.get("commands.default-reason"))));
            }
            case "tempban" -> {
                if (a.length < 3) {
                    s.sendMessage(m.get("commands.usage-tempban"));
                    return;
                }
                long dur = BanManager.parseDuration(a[2]);
                if (dur < 0) {
                    s.sendMessage(m.get("commands.invalid-duration"));
                    return;
                }
                doBan(s, a[1], dur, reasonFrom(a, 3, ChatColor.stripColor(m.get("commands.default-reason"))));
            }
            case "unban" -> {
                if (a.length < 2) {
                    s.sendMessage(m.get("commands.usage-unban"));
                    return;
                }
                BanManager.Ban b = bm.findByName(a[1]);
                if (b == null) {
                    s.sendMessage(m.get("commands.not-banned", "player", a[1]));
                    return;
                }
                bm.remove(b.uuid());
                s.sendMessage(m.get("commands.unban-ok", "player", b.name()));
                vm.log("UNBAN | " + b.name() + " | by " + s.getName());
                vm.discord().status("Ban kaldirildi: " + b.name() + " (yetkili: " + s.getName() + ")");
            }
            case "banlist" -> {
                List<BanManager.Ban> all = bm.active();
                if (all.isEmpty()) {
                    s.sendMessage(m.get("commands.banlist-empty"));
                    return;
                }
                int per = 8;
                int pages = (all.size() + per - 1) / per;
                int page = 1;
                if (a.length > 1) {
                    try {
                        page = Math.max(1, Math.min(pages, Integer.parseInt(a[1])));
                    } catch (NumberFormatException ignored) {
                        // 1. sayfa
                    }
                }
                s.sendMessage(m.get("commands.banlist-header", "page", String.valueOf(page), "pages", String.valueOf(pages),
                        "total", String.valueOf(all.size())));
                long now = System.currentTimeMillis();
                for (int i = (page - 1) * per; i < Math.min(all.size(), page * per); i++) {
                    BanManager.Ban b = all.get(i);
                    s.sendMessage(m.get("commands.banlist-line", "player", b.name(),
                            "check", b.cheat() ? m.checkName(b.check()) : "-",
                            "remaining", b.permanent() ? m.get("words.permanent") : BanManager.fmtDuration(b.until() - now),
                            "id", String.valueOf(b.id())));
                }
            }
            default -> {   // baninfo
                if (a.length < 2) {
                    s.sendMessage(c("&7Kullanim: &f/lac baninfo <oyuncu>"));
                    return;
                }
                BanManager.Ban b = bm.findByName(a[1]);
                if (b == null) {
                    s.sendMessage(m.get("commands.not-banned", "player", a[1]));
                    return;
                }
                long now = System.currentTimeMillis();
                s.sendMessage(m.get("commands.baninfo-header", "player", b.name()));
                info(s, "ID", "#" + b.id());
                info(s, "Sebep", b.reason());
                info(s, "Hile", b.cheat() ? ChatColor.stripColor(m.checkName(b.check())) : "-");
                info(s, "Yetkili", b.by());
                info(s, "Tarih", BanManager.fmtDate(b.created()));
                info(s, "Sure", b.permanent() ? "Kalici" : BanManager.fmtDuration(b.until() - b.created()));
                info(s, "Kalan", b.permanent() ? "Kalici" : BanManager.fmtDuration(b.until() - now));
            }
        }
    }

    private void info(CommandSender s, String key, String value) {
        s.sendMessage(m().get("commands.baninfo-line", "key", key, "value", value));
    }

    private void doBan(CommandSender s, String name, long durMs, String reason) {
        Messages m = m();
        Target t = resolve(name);
        if (t == null) {
            s.sendMessage(m.get("commands.player-not-found"));
            return;
        }
        BanManager bm = vm.bans();
        if (bm.get(t.uuid()) != null) {
            s.sendMessage(m.get("commands.already-banned", "player", t.name()));
            return;
        }
        BanManager.Ban b = bm.ban(t.uuid(), t.name(), reason, "-", s.getName(), durMs);
        bm.kickIfOnline(b);
        bm.broadcast(b);
        s.sendMessage(m.get(durMs <= 0 ? "commands.ban-ok" : "commands.tempban-ok", "player", t.name(), "reason", reason,
                "duration", BanManager.fmtDuration(durMs), "id", String.valueOf(b.id())));
        vm.log("MANUAL-BAN | " + t.name() + " | " + (durMs <= 0 ? "kalici" : BanManager.fmtDuration(durMs)) + " | " + reason + " | by " + s.getName());
        vm.discord().status("Ban: " + t.name() + " | " + (durMs <= 0 ? "kalici" : BanManager.fmtDuration(durMs))
                + " | sebep: " + reason + " | yetkili: " + s.getName());
    }

    @SuppressWarnings("deprecation")
    private void handleKick(CommandSender s, String[] a) {
        Messages m = m();
        if (a.length < 2) {
            s.sendMessage(m.get("commands.usage-kick"));
            return;
        }
        Player p = Bukkit.getPlayerExact(a[1]);
        if (p == null) {
            s.sendMessage(m.get("commands.player-offline"));
            return;
        }
        String reason = reasonFrom(a, 2, ChatColor.stripColor(m.get("commands.default-reason")));
        p.kickPlayer(m.joined("kick-screen", "player", p.getName(), "reason", reason, "staff", s.getName()));
        s.sendMessage(m.get("commands.kick-ok", "player", p.getName()));
        vm.log("KICK | " + p.getName() + " | " + reason + " | by " + s.getName());
    }

    // ------------------------------------------------------------------ yonetim komutlari

    private void handleAdmin(CommandSender s, String sub, String[] a) {
        switch (sub) {
            case "vl" -> {
                if (a.length < 2) {
                    s.sendMessage(c("&7Kullanim: /lac vl <oyuncu>"));
                    return;
                }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) {
                    s.sendMessage(m().get("commands.player-offline"));
                    return;
                }
                PlayerData d = vm.data(t);
                if (d.vl.isEmpty()) {
                    s.sendMessage(c("&a" + t.getName() + " icin aktif ihlal yok."));
                    return;
                }
                s.sendMessage(c("&c" + t.getName() + " &7kanit puani: &e" + String.format(Locale.ROOT, "%.2f", vm.evidenceScore(d))
                        + " &7(ban >= " + String.format(Locale.ROOT, "%.1f", vm.banScore) + ")"));
                for (String line : vm.evidenceLines(d)) {
                    s.sendMessage(c(" &8- &f" + line));
                }
            }
            case "reset" -> {
                if (a.length < 2) {
                    s.sendMessage(c("&7Kullanim: /lac reset <oyuncu>"));
                    return;
                }
                Target t = resolve(a[1]);
                if (t == null) {
                    s.sendMessage(m().get("commands.player-not-found"));
                    return;
                }
                if (t.online() != null) vm.data(t.online()).vl.clear();
                vm.resetOffenses(t.uuid());
                s.sendMessage(c("&a" + t.name() + " ihlal sayaclari ve ban kademesi sifirlandi."));
            }
            case "record" -> {
                if (a.length < 2) {
                    s.sendMessage(c("&7Kullanim: /lac record <oyuncu> (ayni komut kaydi durdurur)"));
                    return;
                }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) {
                    s.sendMessage(m().get("commands.player-offline"));
                    return;
                }
                boolean on = vm.toggleRecord(t);
                s.sendMessage(c(on ? "&aKayit basladi: &f" + vm.recordFile(t.getUniqueId()) : "&eKayit durdu ve dosyaya yazildi."));
            }
            case "effect" -> {
                if (a.length < 2) {
                    s.sendMessage(c("&7Kullanim: /lac effect <oyuncu>  (ban uygulamadan efekti onizler)"));
                    return;
                }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) {
                    s.sendMessage(m().get("commands.player-offline"));
                    return;
                }
                s.sendMessage(c("&eEfekt oynatiliyor (ban uygulanmayacak): &f" + t.getName()));
                BanEffect.play(plugin, vm, t, () -> s.sendMessage(c("&aEfekt bitti, ban UYGULANMADI.")));
            }
            case "discord" -> {
                if (a.length >= 2 && a[1].equalsIgnoreCase("test")) {
                    boolean ok = vm.discord().test(s.getName());
                    s.sendMessage(c(ok ? "&aDiscord test mesaji kuyruga alindi, birkac saniye icinde kanalda gorunmeli."
                            : "&cDiscord kapali ya da webhook gecersiz. discord.yml'i kontrol et (enabled: true, webhook-url)."));
                } else {
                    s.sendMessage(c("&7Kullanim: /lac discord test"));
                }
            }
            case "stats" -> {
                List<String> lines = vm.statsLines();
                if (lines.isEmpty()) {
                    s.sendMessage(c("&aHenuz hic uyari yok."));
                } else {
                    s.sendMessage(c("&cLeoparAC &7check istatistikleri (cok farkli oyuncu = yanlis pozitif belirtisi):"));
                    for (String line : lines) s.sendMessage(c(" &8- &f" + line));
                }
            }
            case "unmute" -> {
                vm.unmuteAll();
                s.sendMessage(c("&aOtomatik susturulan tum checkler tekrar acildi, ban sayaci sifirlandi."));
            }
            case "preview" -> preview(s, a);
            case "reload" -> {
                plugin.reloadConfig();
                vm.reload();
                s.sendMessage(c("&aLeoparAC ayarlari ve mesajlar yenilendi."));
            }
            case "status" -> s.sendMessage(c("&cLeoparAC &7mod: " + (vm.punishMode ? "&cpunish" : "&ealert-only")
                    + " &7| ban sistemi: &f" + vm.punishMethod
                    + " &7| aktif ban: &f" + vm.bans().count()
                    + " &7| TPS: &f" + String.format(Locale.ROOT, "%.1f", vm.tps)));
            default -> s.sendMessage(c("&7Bilinmeyen alt komut. &f/lac &7yaz."));
        }
    }

    /**
     * /lac preview <cheat|cheat-perm|manual|manual-perm|kick|duyuru> [ekran]
     * Mesajlari sohbette gosterir. Sonuna "ekran" yazarsan kendini gercek ban/kick ekraniyla atar
     * (ban uygulanmaz, hemen tekrar girebilirsin).
     */
    @SuppressWarnings("deprecation")
    private void preview(CommandSender s, String[] a) {
        if (a.length < 2) {
            s.sendMessage(c("&7Kullanim: &f/lac preview <cheat|cheat-perm|manual|manual-perm|kick|duyuru> [ekran]"));
            return;
        }
        long now = System.currentTimeMillis();
        String who = s.getName();
        String type = a[1].toLowerCase(Locale.ROOT);
        String text;
        switch (type) {
            case "kick" -> text = m().joined("kick-screen", "player", who, "reason", "Ornek sebep", "staff", "Yetkili");
            case "duyuru" -> text = m().get("broadcast.cheat-ban", "player", who, "reason", "Hile: KillAura-Lerp",
                    "check", m().checkName("KillAura-Lerp"), "duration", BanManager.fmtDuration(86_400_000L), "staff", "LeoparAC", "id", "1234");
            default -> {
                boolean cheat = type.startsWith("cheat");
                boolean perm = type.endsWith("perm");
                if (!cheat && !type.startsWith("manual")) {
                    s.sendMessage(c("&cBilinmeyen tur. &7cheat, cheat-perm, manual, manual-perm, kick, duyuru"));
                    return;
                }
                BanManager.Ban b = new BanManager.Ban(1234, UUID.randomUUID(), who, "Ornek sebep",
                        cheat ? "KillAura-Lerp" : "-", cheat ? "LeoparAC" : "Yetkili", now, perm ? 0 : now + 86_400_000L);
                text = vm.bans().screen(b);
            }
        }
        if (a.length >= 3 && a[2].equalsIgnoreCase("ekran") && s instanceof Player p) {
            p.kickPlayer(text);
            return;
        }
        for (String line : text.split("\n", -1)) s.sendMessage(line);
    }

    // ------------------------------------------------------------------ tab

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            for (String x : SUBS) {
                if (x.startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(x);
            }
        } else if (a.length == 2) {
            String sub = a[0].toLowerCase(Locale.ROOT);
            if (sub.equals("unban") || sub.equals("baninfo")) {
                for (BanManager.Ban b : vm.bans().active()) {
                    if (b.name().toLowerCase(Locale.ROOT).startsWith(a[1].toLowerCase(Locale.ROOT))) out.add(b.name());
                }
            } else if (Arrays.asList("ban", "tempban", "kick", "vl", "reset", "record", "effect").contains(sub)) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase(Locale.ROOT).startsWith(a[1].toLowerCase(Locale.ROOT))) out.add(p.getName());
                }
            }
        } else if (a.length == 3 && a[0].equalsIgnoreCase("tempban")) {
            for (String d : new String[]{"30m", "1h", "1d", "3d", "7d", "30d", "perm"}) {
                if (d.startsWith(a[2].toLowerCase(Locale.ROOT))) out.add(d);
            }
        }
        return out;
    }
}
