package com.leopar.ac;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Rotasyon (GCD, smooth, snap) ve Elytra (target, speed, hover) kontrolleri. */
public final class MovementListener implements Listener {
    private final ViolationManager vm;

    public MovementListener(ViolationManager vm) {
        this.vm = vm;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        Player p = e.getPlayer();
        PlayerData d = vm.data(p);
        long now = System.currentTimeMillis();

        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double dz = to.getZ() - from.getZ();
        double h = Math.hypot(dx, dz);
        d.hSpeed = h;
        d.ySpeed = dy;
        d.prevEye = from.toVector().add(new Vector(0, p.getEyeHeight(), 0));
        d.pushRot(to.getYaw(), to.getPitch());

        if (!vm.shouldCheck(p)) return;
        if (now - d.lastTeleport < 1500 || p.isInsideVehicle()) return;
        if (h > 9.0 || Math.abs(dy) > 9.0) return;   // teleport benzeri atlama

        boolean rot = from.getYaw() != to.getYaw() || from.getPitch() != to.getPitch();
        if (rot) rotationChecks(p, d, from, to, now);

        if (p.isGliding()) {
            elytraChecks(p, d, to, now, rot, h, dy);
        } else {
            d.resetElytra();
        }
    }

    private void rotationChecks(Player p, PlayerData d, Location from, Location to, long now) {
        boolean combat = now - d.lastAttack < 3000;
        double dyaw = MathUtil.normYaw(to.getYaw() - from.getYaw());
        double dpitch = to.getPitch() - from.getPitch();

        // Hedefe orantili donus (Leopar Client aura imzasi): combat'tan bagimsiz, her donuste
        if (vm.enabled(Check.AIM_LERP) && (Math.abs(dyaw) > 0.3 || Math.abs(dpitch) > 0.3)) {
            lerpCheck(p, d, from, dyaw, dpitch, now);
        }

        // Snap: hedefe sert donus -> vurus -> geri donus
        if (d.snapTime > 0) {
            double s = d.snapDelta;
            if (now - d.snapTime <= 250
                    && Math.abs(now - d.lastAttack) <= 500
                    && Math.signum(dyaw) == -Math.signum(s)
                    && Math.abs(dyaw) >= 0.6 * Math.abs(s)
                    && Math.abs(dyaw + s) < 0.4 * Math.abs(s)) {
                vm.flag(p, Check.AIM_SNAP, 1.0, String.format(Locale.ROOT, "snap=%.1f geri=%.1f", s, dyaw));
            }
            d.snapTime = 0;
        }
        if (Math.abs(dyaw) >= vm.snapDeg) {
            d.snapDelta = dyaw;
            d.snapTime = now;
        }

        if (!combat) {
            d.pitchSamples.clear();
            d.yawDeltas.clear();
            return;
        }

        // GCD / hassasiyet uyumu
        double ap = Math.abs(dpitch);
        if (ap > 0.002 && ap < 30.0 && Math.abs(to.getPitch()) < 88.5 && Math.abs(from.getPitch()) < 88.5) {
            d.pitchSamples.addLast(ap);
            if (d.pitchSamples.size() >= 40) {
                double fit = MathUtil.bestSensitivityFit(d.pitchSamples, 1.2E-4);
                if (fit < vm.gcdFit) {
                    vm.flag(p, Check.AIM_GCD, 1.0, String.format(Locale.ROOT, "uyum=%.2f", fit));
                }
                d.pitchSamples.clear();
            }
        }

        // Mekanik (sabit hiz / sabit ivme) rotasyon
        if (Math.abs(dyaw) > 0.0) {
            d.yawDeltas.addLast(dyaw);
            if (d.yawDeltas.size() > 10) d.yawDeltas.removeFirst();
            if (d.yawDeltas.size() == 10 && MathUtil.isMechanicalRotation(d.yawDeltas)) {
                vm.flag(p, Check.AIM_SMOOTH, 1.5, "10 tick ust uste sabit donus");
                d.yawDeltas.clear();
            }
        }
    }

    private void elytraChecks(Player p, PlayerData d, Location to, long now, boolean rot, double h, double dy) {
        boolean boosted = now - d.lastBoost < 4000 || now - d.lastVelocity < 2500;

        // Hiz limiti
        if (h > vm.elytraMaxSpeed) {
            vm.flag(p, Check.ELYTRA_SPEED, 1.5, String.format(Locale.ROOT, "hiz=%.2f b/t", h));
        }

        // Havada asili kalma
        if (!boosted && Math.abs(dy) < 0.004 && h > 0.15) {
            if (++d.hoverTicks >= 22) {
                vm.flag(p, Check.ELYTRA_HOVER, 1.0, "sabit yukseklikte suzulme");
                d.hoverTicks = 12;
            }
        } else {
            d.hoverTicks = 0;
        }

        // Roketsiz, dusuk yatay hizla yukselme
        if (!boosted && dy > 0.06 && h < 0.35) {
            if (++d.riseTicks >= 8) {
                vm.flag(p, Check.ELYTRA_HOVER, 1.5, "roketsiz yukselme");
                d.riseTicks = 4;
            }
        } else {
            d.riseTicks = 0;
        }

        if (rot) trackTarget(p, d, to, h);
    }

    /** ElytraTarget: hizli ucarken hareket eden hedefe tam (0.3 derece altinda) kilitli kalan bakis. */
    private void trackTarget(Player p, PlayerData d, Location to, double h) {
        Player best = null;
        double bd = 4096.0;
        Location pl = p.getLocation();
        for (Player o : p.getWorld().getPlayers()) {
            if (o == p || o.getGameMode() == GameMode.SPECTATOR || !p.canSee(o)) continue;
            double ds = o.getLocation().distanceSquared(pl);
            if (ds < bd && ds > 9.0) {
                bd = ds;
                best = o;
            }
        }
        if (best == null || h < 0.5 || d.prevEye == null) {
            d.trackTicks = 0;
            d.lastLos = null;
            return;
        }

        Vector eye = d.prevEye;
        double[][] path = pathFor(best);
        double err = AimMath.minLookError(eye.getX(), eye.getY(), eye.getZ(), to.getYaw(), to.getPitch(),
                path, path.length, 0.1, null);
        Vector los = new Vector(path[0][0] - eye.getX(), path[0][1] - eye.getY(), path[0][2] - eye.getZ());
        boolean same = best.getEntityId() == d.trackTargetId;
        d.trackTargetId = best.getEntityId();
        double losRate = (d.lastLos != null && same) ? MathUtil.angle(d.lastLos, los) : 0.0;
        d.lastLos = los;

        if (err < vm.trackError && losRate > vm.trackLosRate) {
            if (++d.trackTicks >= vm.trackTicks) {
                vm.flag(p, Check.ELYTRA_TRACK, 2.0, String.format(Locale.ROOT,
                        "kilit hata=%.2f los=%.2f hiz=%.2f", err, losRate, h));
                d.trackTicks = vm.trackTicks / 2;
            }
        } else if (err > vm.trackError * 4.0) {
            d.trackTicks = Math.max(0, d.trackTicks - 2);
        }
    }

    /**
     * Donus, "beklenen = hata * faktor" kuralina uyuyor mu? Yakindaki en yakin 2 canli varlik denenir
     * (oyuncu ve mob). Istemci gecikmesi icin hedefin gecmis konumlari taranir.
     */
    private void lerpCheck(Player p, PlayerData d, Location from, double dyaw, double dpitch, long now) {
        if (d.prevEye == null) return;
        List<Entity> cs = candidates(p, d, now);
        if (cs.isEmpty()) {
            d.lerpStreak = 0;
            return;
        }
        Vector eye = d.prevEye;
        int state = AimMath.NO_INFO;
        double lag = 0;
        double fac = 0;
        double[] out = new double[4];
        outer:
        for (Entity e : cs) {
            if (!e.isValid()) continue;
            double[][] path = pathFor(e);
            for (double f : vm.lerpFactors) {
                int st = AimMath.lerp(eye.getX(), eye.getY(), eye.getZ(), from.getYaw(), from.getPitch(),
                        dyaw, dpitch, path, path.length, f, vm.lerpMaxTurn, out);
                if (st == AimMath.MATCH) {
                    state = st;
                    lag = out[0];
                    fac = f;
                    break outer;
                }
                if (st == AimMath.MISMATCH) state = st;
            }
        }
        if (state == AimMath.MATCH) {
            if (d.lerpStreak > 0 && Math.abs(lag - d.lerpLag) > 1.5) d.lerpStreak = 0;
            d.lerpStreak++;
            d.lerpLag = lag;
            if (d.lerpStreak >= vm.lerpStreak) {
                vm.flag(p, Check.AIM_LERP, 2.0, String.format(Locale.ROOT,
                        "orantili donus k=%.2f seri=%d lag=%.1ft", fac, d.lerpStreak, lag));
                d.lerpStreak = vm.lerpStreak / 2;
            }
        } else if (state == AimMath.MISMATCH) {
            d.lerpStreak = 0;
        }
    }

    private List<Entity> candidates(Player p, PlayerData d, long now) {
        if (d.cands != null && now - d.candTime < 150) return d.cands;
        Vector eye = d.prevEye;
        Entity e1 = null;
        Entity e2 = null;
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (Entity e : p.getNearbyEntities(4.5, 4.5, 4.5)) {
            if (!(e instanceof LivingEntity) || e instanceof ArmorStand) continue;
            if (e instanceof Player o && (o.getGameMode() == GameMode.SPECTATOR || !p.canSee(o))) continue;
            double ds = e.getBoundingBox().getCenter().distanceSquared(eye);
            if (ds < d1) {
                e2 = e1;
                d2 = d1;
                e1 = e;
                d1 = ds;
            } else if (ds < d2) {
                e2 = e;
                d2 = ds;
            }
        }
        List<Entity> out = new ArrayList<>(2);
        if (e1 != null) out.add(e1);
        if (e2 != null) out.add(e2);
        d.cands = out;
        d.candTime = now;
        return out;
    }

    /** path[k] = hedefin k tick onceki merkezi. Oyuncular icin gercek gecmis, moblar icin hizdan turetilir. */
    private double[][] pathFor(Entity e) {
        PlayerData td = (e instanceof Player) ? vm.peek(e.getUniqueId()) : null;
        if (td != null && td.history.size() >= 2) {
            int n = Math.min(9, td.history.size());
            double[][] path = new double[n][];
            Iterator<PlayerData.Snap> it = td.history.descendingIterator();
            for (int k = 0; k < n; k++) {
                Vector c = it.next().box().getCenter();
                path[k] = new double[]{c.getX(), c.getY(), c.getZ()};
            }
            return path;
        }
        Vector c = e.getBoundingBox().getCenter();
        Vector v = e.getVelocity();
        double[][] path = new double[9][];
        for (int k = 0; k < 9; k++) {
            path[k] = new double[]{c.getX() - v.getX() * k, c.getY() - v.getY() * k, c.getZ() - v.getZ() * k};
        }
        return path;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTeleport(PlayerTeleportEvent e) {
        PlayerData d = vm.data(e.getPlayer());
        d.lastTeleport = System.currentTimeMillis();
        d.pitchSamples.clear();
        d.yawDeltas.clear();
        d.snapTime = 0;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        vm.data(e.getPlayer()).lastTeleport = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBoost(PlayerElytraBoostEvent e) {
        vm.data(e.getPlayer()).lastBoost = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onVelocity(PlayerVelocityEvent e) {
        vm.data(e.getPlayer()).lastVelocity = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        vm.data(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        vm.remove(e.getPlayer().getUniqueId());
    }
}
