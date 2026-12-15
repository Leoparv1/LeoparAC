package com.leopar.ac;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Vurus tabanli kontroller: Reach, Angle(hitbox), Wall, Multi, Inventory,
 * AimLock, ElytraTarget-Aim, Criticals.
 */
public final class CombatListener implements Listener {
    private final ViolationManager vm;

    public CombatListener(ViolationManager vm) {
        this.vm = vm;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent e) {
        Player p = e.getPlayer();
        Entity t = e.getAttacked();
        PlayerData d = vm.data(p);
        long now = System.currentTimeMillis();

        d.attackStamps.addLast(now);
        ClickListener.click(vm, p, d);

        int cancel = 0;
        try {
            if (vm.shouldCheck(p) && t instanceof LivingEntity && (t instanceof Player || vm.checkMobs)) {
                cancel = analyze(p, d, t, now);
            }
        } finally {
            d.lastAttack = now;
            d.lastTargetId = t.getEntityId();
        }
        if (cancel == 2 || (cancel == 1 && vm.cancelHits)) e.setCancelled(true);
    }

    /** @return 0: temiz, 1: supheli (cancel-hits aciksa iptal), 2: imza yakalandi (her zaman iptal) */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInvOpen(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p) vm.data(p).invChange = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInvClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player p) vm.data(p).invChange = System.currentTimeMillis();
    }

    private int analyze(Player p, PlayerData d, Entity t, long now) {
        boolean forced = now < d.cancelUntil;   // aura/elytra imzasi yakalanan oyuncunun vuruslari etkisiz
        boolean bad = false;
        boolean blatant = false;
        boolean targetIsPlayer = t instanceof Player;
        PlayerData td = targetIsPlayer ? vm.peek(t.getUniqueId()) : null;

        // 1) Envanter acikken vurus (sandik, firin vb.)
        InventoryType it = p.getOpenInventory().getType();
        if (it != InventoryType.CRAFTING && it != InventoryType.CREATIVE && now - d.invChange > 600) {
            vm.flag(p, Check.INVENTORY, 1.0, "inv=" + it.name());
            bad = true;
        }

        List<BoundingBox> boxes = candidateBoxes(t, td, p, now);
        Vector eye = p.getEyeLocation().toVector();
        Vector prevEye = d.prevEye;

        // 2) Reach (lag compensation: hedefin gecmis konumlarina da bakilir)
        double min = Double.MAX_VALUE;
        for (BoundingBox b : boxes) {
            min = Math.min(min, MathUtil.distToBox(eye, b));
            if (prevEye != null) min = Math.min(min, MathUtil.distToBox(prevEye, b));
        }
        double tol = vm.reachTol;
        if (!targetIsPlayer) tol += 0.35;
        tol += Math.min(0.35, p.getPing() / 1000.0 * 0.5);   // ping arttikca tolerans artar
        if (p.isGliding()) tol += Math.min(2.0, d.hSpeed);
        double limit = vm.reachMax + tol;
        if (min > limit) {
            double add = 1.0 + Math.min(3.0, (min - limit) * 2.0);
            vm.flag(p, Check.REACH, add, String.format(Locale.ROOT, "reach=%.2f limit=%.2f", min, limit));
            bad = true;
            if (min > limit + 1.0) blatant = true;
        }

        // Mevcut + onceki rotasyonlar (paket gecikmesi icin)
        Location cur = p.getLocation();
        int n = 1 + Math.min(3, d.rotCount);
        float[] ys = new float[n];
        float[] ps = new float[n];
        ys[0] = cur.getYaw();
        ps[0] = cur.getPitch();
        for (int i = 1; i < n; i++) {
            ys[i] = d.rotYaw[i - 1];
            ps[i] = d.rotPitch[i - 1];
        }

        // 3) Angle: istemci tiklarken o anki kamera rotasyonunu kullanir, ama bu rotasyon sunucuya
        //    saldiri paketinden SONRAKI pakette gelir. Bu yuzden kontrol sonraki pakete ertelenir
        //    ve iki rotasyon arasindaki YAY taranir (hizli donuste yanlis flag olmasin diye).
        if (min < 6.0 && vm.enabled(Check.ANGLE)) {
            d.pendAngle = new PlayerData.PendAngle(now, boxes, eye, prevEye, ys[0], ps[0]);
        }

        // 4) Wall: arada blok varken vurus
        if (min < 6.0 && wallBlocked(p, eye, boxes)) {
            vm.flag(p, Check.WALL, 1.5, "blok arkasindan vurus");
            bad = true;
        }

        // 5) Multi aura
        boolean lowPing = p.getPing() < 150;   // yuksek pingde paketler birikip ayni tick'te islenebilir
        if (lowPing && d.lastTargetId != -1 && d.lastTargetId != t.getEntityId() && now - d.lastAttack < 40) {
            vm.flag(p, Check.MULTI, 1.5, "ayni tick farkli hedef");
            bad = true;
        }
        d.recentTargets.addLast(new long[]{now, t.getEntityId()});
        while (!d.recentTargets.isEmpty() && now - d.recentTargets.peekFirst()[0] > 350) d.recentTargets.removeFirst();
        Set<Long> ids = new HashSet<>();
        for (long[] r : d.recentTargets) ids.add(r[1]);
        if (lowPing && ids.size() >= 3) {
            vm.flag(p, Check.MULTI, 2.0, "350ms'de " + ids.size() + " farkli hedef");
            bad = true;
        }

        // 6) Aim istatistikleri
        Vector center = boxes.get(0).getCenter();
        double err = MathUtil.angle(MathUtil.dir(ys[0], ps[0]), center.clone().subtract(eye));
        double tSpeed = targetSpeed(t, td);
        if (vm.isRecording(p.getUniqueId())) {
            vm.rec(p.getUniqueId(), String.format(Locale.ROOT, "A,%d,%d,%d,%.3f,%.3f,%.3f,%d",
                    now, t.getEntityId(), targetIsPlayer ? 1 : 0, min, err, tSpeed, p.isGliding() ? 1 : 0));
        }

        if (p.isGliding()) {
            // ElytraTarget: yuksek hizda ust uste kusursuz nisan
            if (d.hSpeed > 0.6 && min >= 2.0) {
                if (now - d.lastAimRecord > 5000) d.elytraAimErrors.clear();
                d.lastAimRecord = now;
                d.elytraAimErrors.addLast(err);
                if (d.elytraAimErrors.size() > 6) d.elytraAimErrors.removeFirst();
                if (d.elytraAimErrors.size() >= 5
                        && MathUtil.mean(d.elytraAimErrors) < vm.elytraAimMean
                        && MathUtil.max(d.elytraAimErrors) < 5.0) {
                    vm.flag(p, Check.ELYTRA_AIM, 2.0, String.format(Locale.ROOT,
                            "elytra'da kusursuz nisan ort=%.2f hiz=%.2f", MathUtil.mean(d.elytraAimErrors), d.hSpeed));
                    d.elytraAimErrors.clear();
                }
            }
        } else if (min >= 2.0 && tSpeed > 0.10) {
            if (now - d.lastAimRecord > 4000) d.aimErrors.clear();
            d.lastAimRecord = now;
            d.aimErrors.addLast(err);
            if (d.aimErrors.size() > 12) d.aimErrors.removeFirst();
            if (d.aimErrors.size() >= 10) {
                double m = MathUtil.mean(d.aimErrors);
                double s = MathUtil.std(d.aimErrors);
                if (m < vm.aimLockMean && s < vm.aimLockStd) {
                    vm.flag(p, Check.AIM_LOCK, 2.0, String.format(Locale.ROOT, "ort=%.2f std=%.2f", m, s));
                    d.aimErrors.clear();
                }
            }
        }

        // 7) Criticals (paket/mikro-ziplama)
        if (criticalSuspicious(p)) {
            d.critBuffer += 1.0;
            if (d.critBuffer >= 3.0) {
                vm.flag(p, Check.CRITICALS, 1.5, "yerdeyken crit");
                d.critBuffer = 1.5;
            }
        } else {
            d.critBuffer = Math.max(0.0, d.critBuffer - 0.25);
        }

        return (forced || blatant) ? 2 : (bad ? 1 : 0);
    }

    /**
     * Ertelenmis Angle kontrolu. yaw1/pitch1: saldirinin ait oldugu tick'in rotasyon paketi.
     * Tiklama, onceki ve bu rotasyon arasindaki herhangi bir noktada olmus olabilir; hitbox o yay
     * uzerinde bir yerde bakis dogrultusuna giriyorsa ihlal yoktur.
     */
    public static void resolveAngle(ViolationManager vm, Player p, PlayerData d, float yaw1, float pitch1, long now) {
        PlayerData.PendAngle pa = d.pendAngle;
        if (pa == null) return;
        d.pendAngle = null;
        if (!vm.shouldCheck(p)) return;

        double dYaw = MathUtil.normYaw(yaw1 - pa.yaw0());
        double dPitch = pitch1 - pa.pitch0();
        double arc = Math.hypot(dYaw, dPitch);
        if (arc > 25.0 || now < d.fastRotUntil) return;   // hizli donus: tiklama anindaki rotasyon belirsiz, atla

        int steps = Math.min(16, Math.max(2, (int) Math.ceil(arc / 2.0)));
        Vector[] eyes = pa.prevEye() == null ? new Vector[]{pa.eye()} : new Vector[]{pa.eye(), pa.prevEye()};
        double bestOff = 180.0;
        boolean wide = false;
        for (int i = 0; i <= steps; i++) {
            double f = i / (double) steps;
            Vector dir = MathUtil.dir((float) (pa.yaw0() + dYaw * f), (float) (pa.pitch0() + dPitch * f));
            for (Vector ev : eyes) {
                for (BoundingBox b : pa.boxes()) {
                    BoundingBox big = b.clone().expand(vm.angleExpand);
                    if (big.contains(ev) || big.rayTrace(ev, dir, 10.0) != null) return;   // isabet var, sorun yok
                    if (!wide) {
                        // hitbox genisletme (Hitboxes modulu): normal toleransin disinda ama 0.30 daha genis kutuda
                        BoundingBox w2 = b.clone().expand(vm.angleExpand + 0.30);
                        if (w2.contains(ev) || w2.rayTrace(ev, dir, 10.0) != null) wide = true;
                    }
                    bestOff = Math.min(bestOff, MathUtil.angle(dir, b.getCenter().subtract(ev)));
                }
            }
        }
        if (wide) {
            vm.flag(p, Check.HITBOX, 1.0, String.format(Locale.ROOT, "hitbox disi vurus (genisletilmis kutuda), donus=%.1f", arc));
            return;
        }
        double w = bestOff > 60 ? 3.0 : (bestOff > 30 ? 1.5 : 0.5);
        vm.flag(p, Check.ANGLE, w, String.format(Locale.ROOT, "hitbox kacirdi, aci=%.1f, donus=%.1f", bestOff, arc));
    }

    private List<BoundingBox> candidateBoxes(Entity t, PlayerData td, Player p, long now) {
        List<BoundingBox> list = new ArrayList<>(8);
        list.add(t.getBoundingBox().clone());
        if (td != null) {
            long window = Math.min(600L, p.getPing() + (long) vm.lagExtraMs);
            for (PlayerData.Snap s : td.history) {
                if (now - s.time() <= window) list.add(s.box());
            }
        }
        return list;
    }

    private boolean looksAt(Vector eye, Vector prevEye, float[] ys, float[] ps, List<BoundingBox> boxes) {
        Vector[] eyes = prevEye == null ? new Vector[]{eye} : new Vector[]{eye, prevEye};
        for (int i = 0; i < ys.length; i++) {
            Vector dir = MathUtil.dir(ys[i], ps[i]);
            for (Vector ev : eyes) {
                for (BoundingBox b : boxes) {
                    BoundingBox big = b.clone().expand(vm.angleExpand);
                    if (big.contains(ev)) return true;
                    if (big.rayTrace(ev, dir, 10.0) != null) return true;
                }
            }
        }
        return false;
    }

    private boolean wallBlocked(Player p, Vector eye, List<BoundingBox> boxes) {
        World w = p.getWorld();
        Location eyeLoc = p.getEyeLocation();
        int n = boxes.size();
        int[] idx = n >= 3 ? new int[]{0, n / 2, n - 1} : (n == 2 ? new int[]{0, 1} : new int[]{0});
        for (int i : idx) {
            BoundingBox b = boxes.get(i);
            Vector c = b.getCenter();
            Vector low = new Vector(c.getX(), b.getMinY() + 0.2, c.getZ());
            Vector high = new Vector(c.getX(), b.getMaxY() - 0.1, c.getZ());
            Vector near = MathUtil.closestPoint(eye, b);
            for (Vector pt : new Vector[]{c, low, high, near}) {
                if (!blocked(w, eyeLoc, eye, pt)) return false;
            }
        }
        return true;
    }

    private boolean blocked(World w, Location eyeLoc, Vector eye, Vector pt) {
        Vector dir = pt.clone().subtract(eye);
        double dist = dir.length();
        if (dist < 0.6) return false;
        dir.multiply(1.0 / dist);
        RayTraceResult r = w.rayTraceBlocks(eyeLoc, dir, dist - 0.05, FluidCollisionMode.NEVER, true);
        return r != null && r.getHitBlock() != null;
    }

    private double targetSpeed(Entity t, PlayerData td) {
        if (td != null && td.history.size() >= 4) {
            Iterator<PlayerData.Snap> it = td.history.descendingIterator();
            PlayerData.Snap last = it.next();
            PlayerData.Snap older = last;
            while (it.hasNext()) {
                older = it.next();
                if (last.time() - older.time() >= 150) break;
            }
            long dt = last.time() - older.time();
            if (dt <= 0) return 0;
            Vector a = last.box().getCenter();
            Vector b = older.box().getCenter();
            double dist = Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
            return dist / (dt / 50.0);
        }
        Vector v = t.getVelocity();
        return Math.hypot(v.getX(), v.getZ());
    }

    private boolean criticalSuspicious(Player p) {
        float fd = p.getFallDistance();
        if (p.isOnGround() || fd <= 0f || fd > 0.1f) return false;
        if (p.isGliding() || p.isInWater() || p.isInsideVehicle()) return false;
        if (p.hasPotionEffect(PotionEffectType.LEVITATION) || p.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return false;
        Location l = p.getLocation();
        if (Tag.CLIMBABLE.isTagged(l.getBlock().getType())) return false;
        Block below = l.clone().subtract(0, 0.11, 0).getBlock();
        return below.getType().isSolid();
    }
}
