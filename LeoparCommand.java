package com.leopar.ac;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class LeoparCommand implements CommandExecutor, TabCompleter {
    private final LeoparAC plugin;
    private final ViolationManager vm;

    public LeoparCommand(LeoparAC plugin, ViolationManager vm) {
        this.plugin = plugin;
        this.vm = vm;
    }

    private static String c(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (a.length == 0) {
            s.sendMessage(c("&cLeoparAC &7- /lac alerts | vl <oyuncu> | reset <oyuncu> | record <oyuncu> | stats | unmute | effect <oyuncu> | discord test | reload | status"));
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "alerts" -> {
                if (!(s instanceof Player p)) {
                    s.sendMessage("Sadece oyuncular kullanabilir.");
                    return true;
                }
                boolean on = vm.toggleAlerts(p.getUniqueId());
                s.sendMessage(c("&cLeoparAC &7uyarilar: " + (on ? "&aacik" : "&ckapali")));
            }
            case "vl" -> {
                if (a.length < 2) {
                    s.sendMessage(c("&7Kullanim: /lac vl <oyuncu>"));
                    return true;
                }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) {
                    s.sendMessage(c("&cOyuncu cevrimdisi."));
                    return true;
                }
                PlayerData d = vm.data(t);
                if (d.vl.isEmpty()) {
                    s.sendMessage(c("&a" + t.getName() + " icin aktif ihlal yok."));
                    return true;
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
                    return true;
                }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) {
                    s.sendMessage(c("&cOyuncu cevrimdisi."));
                    return true;
                }
                vm.data(t).vl.clear();
                vm.resetOffenses(t.getUniqueId());
                s.sendMessage(c("&a" + t.getName() + " ihlal sayaclari sifirlandi."));
            }
            case "record" -> {
                if (a.length < 2) {
                    s.sendMessage(c("&7Kullanim: /lac record <oyuncu> (ayni komut kaydi durdurur)"));
                    return true;
                }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) {
                    s.sendMessage(c("&cOyuncu cevrimdisi."));
                    return true;
                }
                boolean on = vm.toggleRecord(t);
                s.sendMessage(c(on ? "&aKayit basladi: &f" + vm.recordFile(t.getUniqueId()) : "&eKayit durdu ve dosyaya yazildi."));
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
                java.util.List<String> lines = vm.statsLines();
                if (lines.isEmpty()) {
                    s.sendMessage(c("&aHenuz hic uyari yok."));
                } else {
                    s.sendMessage(c("&cLeoparAC &7check istatistikleri (cok farkli oyuncu = yanlis pozitif belirtisi):"));
                    for (String line : lines) s.sendMessage(c(" &8- &f" + line));
                }
            }
            case "unmute" -> {
                vm.unmuteAll();
                s.sendMessage(c("&aOtomatik susturulan tum checkler tekrar acildi."));
            }
            case "effect" -> {
                if (a.length < 2) {
                    s.sendMessage(c("&7Kullanim: /lac effect <oyuncu>  (ban uygulamadan efekti onizler)"));
                    return true;
                }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) {
                    s.sendMessage(c("&cOyuncu cevrimdisi."));
                    return true;
                }
                s.sendMessage(c("&eEfekt oynatiliyor (ban uygulanmayacak): &f" + t.getName()));
                BanEffect.play(plugin, vm, t, () -> s.sendMessage(c("&aEfekt bitti, ban UYGULANMADI.")));
            }
            case "reload" -> {
                plugin.reloadConfig();
                vm.reload();
                s.sendMessage(c("&aLeoparAC ayarlari yenilendi."));
            }
            case "status" -> {
                s.sendMessage(c("&cLeoparAC &7mod: " + (vm.punishMode ? "&cpunish" : "&ealert-only")
                        + " &7| TPS: &f" + String.format(Locale.ROOT, "%.1f", vm.tps)
                        + " &7| hit-iptal: &f" + vm.cancelHits));
            }
            default -> s.sendMessage(c("&7Bilinmeyen alt komut."));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            for (String x : new String[]{"alerts", "vl", "reset", "record", "discord", "stats", "unmute", "effect", "reload", "status"}) {
                if (x.startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(x);
            }
        } else if (a.length == 2 && (a[0].equalsIgnoreCase("vl") || a[0].equalsIgnoreCase("reset") || a[0].equalsIgnoreCase("record") || a[0].equalsIgnoreCase("effect"))) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(a[1].toLowerCase(Locale.ROOT))) out.add(p.getName());
            }
        }
        return out;
    }
}
