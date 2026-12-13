package com.leopar.ac;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.UUID;

/**
 * Ban efekti: oyuncu havaya firlar, tepede patlama efektiyle patlar, sonra ban komutu calisir.
 * Tamamen gorsel: gercek patlama yok, blok/oyuncu hasari yok. Efektler konsol komutlariyla
 * ("execute as <oyuncu> at @s run particle ...") uretilir; boylece ozel dunyalarda ve Nether/End'de de
 * dogru yerde gorunur.
 */
public final class BanEffect {
    private BanEffect() {}

    private static void cmd(String name, String command) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "execute as " + name + " at @s run " + command);
    }

    /**
     * @param afterEffect efekt bitince (ya da oyuncu cikarsa hemen) calisir; ban komutu burada verilir
     */
    public static void play(LeoparAC plugin, ViolationManager vm, Player p, Runnable afterEffect) {
        final String name = p.getName();
        // komut enjeksiyonuna karsi: sadece normal Minecraft adlari
        if (!name.matches("\\w{1,16}")) {
            afterEffect.run();
            return;
        }

        final UUID id = p.getUniqueId();
        final int total = Math.max(10, vm.banEffectTicks);
        final boolean wasInvulnerable = p.isInvulnerable();

        p.setInvulnerable(true);                                  // dusme hasari almasin
        p.setVelocity(new Vector(0, vm.banEffectLaunch, 0));      // havaya firlat
        if (vm.banEffectTitle) {
            p.sendTitle(ChatColor.RED + "HILE TESPIT EDILDI", ChatColor.GRAY + "Hesabin banlaniyor...", 0, total + 20, 5);
        }
        if (vm.banEffectSound) cmd(name, "playsound minecraft:entity.firework_rocket.launch master @a ~ ~ ~ 3 1");

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                Player pl = Bukkit.getPlayer(id);
                if (pl == null || !pl.isOnline()) {      // havadayken cikis yaparsa hemen banla
                    cancel();
                    afterEffect.run();
                    return;
                }
                t++;
                if (t % 2 == 0) {                        // yukselirken alev ve duman izi
                    cmd(name, "particle minecraft:flame ~ ~ ~ 0.3 0.3 0.3 0.02 10 force");
                    cmd(name, "particle minecraft:large_smoke ~ ~ ~ 0.2 0.2 0.2 0.01 4 force");
                }
                if (t >= total) {
                    cancel();
                    explode(pl, name, vm);
                    afterEffect.run();
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        Player q = Bukkit.getPlayer(id);   // ban basarisiz olduysa dokunulmazlik kalmasin
                        if (q != null) q.setInvulnerable(wasInvulnerable);
                    }, 40L);
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private static void explode(Player pl, String name, ViolationManager vm) {
        Location l = pl.getLocation();
        cmd(name, "particle minecraft:explosion_emitter ~ ~1 ~ 0 0 0 0 2 force");
        cmd(name, "particle minecraft:firework ~ ~1 ~ 1 1 1 0.25 120 force");
        cmd(name, "particle minecraft:lava ~ ~1 ~ 1.5 1.5 1.5 0 50 force");
        cmd(name, "particle minecraft:large_smoke ~ ~1 ~ 1 1 1 0.05 40 force");
        if (vm.banEffectSound) {
            cmd(name, "playsound minecraft:entity.generic.explode master @a ~ ~ ~ 6 0.9");
            cmd(name, "playsound minecraft:entity.firework_rocket.blast master @a ~ ~ ~ 4 1");
        }
        if (l.getWorld() != null) l.getWorld().strikeLightningEffect(l);   // sadece gorsel yildirim
    }
}
