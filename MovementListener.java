package com.leopar.ac;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.Tag;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryType;
import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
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
        final double prevDy = d.ySpeed;
        d.hSpeed = h;
        d.ySpeed = dy;
        d.prevEye = from.toVector().add(new Vector(0, p.getEyeHeight(), 0));
        d.pushRot(to.getYaw(), to.getPitch());
        if (d.pendAngle != null) CombatListener.resolveAngle(vm, p, d, to.getYaw(), to.getPitch(), now);
        if (vm.isRecording(p.getUniqueId())) {
            vm.rec(p.getUniqueId(), String.format(Locale.ROOT, "M,%d,%.5f,%.5f,%.5f,%.5f,%.4f,%.4f,%.4f,%d,%d",
                    now, to.getYaw(), to.getPitch(), MathUtil.normYaw(to.getYaw() - from.getYaw()),
                    to.getPitch() - from.getPitch(), to.getX(), to.getY(), to.getZ(),
                    p.isGliding() ? 1 : 0, p.getPing()));
        }

        if (!vm.shouldCheck(p)) return;
        if (now - d.lastTeleport < 1500 || p.isInsideVehicle()) return;
        if (h > 9.0 || Math.abs(dy) > 9.0) return;   // teleport benzeri atlama

        timerCheck(p, d, now);

        boolean rot = from.getYaw() != to.getYaw() || from.getPitch() != to.getPitch();
        if (rot) rotationChecks(p, d, from, to, now);

        if (p.isGliding()) {
            elytraChecks(p, d, to, now, rot, h, dy);
            d.lastGlide = now;
            d.flyStreak = 0;
            d.speedStreak = 0;
            d.airTicks = 0;
        } else {
            d.resetElytra();
            movementChecks(p, d, to, now, h, dy, prevDy);
        }
    }

    private static boolean isSlippery(Material m) {
        return m == Material.ICE || m == Material.PACKED_ICE || m == Material.BLUE_ICE || m == Material.FROSTED_ICE
                || m == Material.SLIME_BLOCK || m == Material.SOUL_SAND || m == Material.SOUL_SOIL || m == Material.HONEY_BLOCK;
    }

    private static boolean isSoftLanding(Material m) {
        return m == Material.WATER || m == Material.LAVA || m == Material.SLIME_BLOCK || m == Material.HAY_BLOCK
                || m == Material.HONEY_BLOCK || m == Material.COBWEB || m == Material.POWDER_SNOW || m == Material.SCAFFOLDING
                || m == Material.SWEET_BERRY_BUSH || m == Material.VINE || m == Material.BUBBLE_COLUMN
                || Tag.CLIMBABLE.isTagged(m) || Tag.BEDS.isTagged(m);
    }

    private static boolean isFluid(Material m) {
        return m == Material.WATER || m == Material.LAVA;
    }

    /** Kullanirken yavaslatmayan esyalar (kalkan, durbun, firca, boynuz): NoSlow disi. */
    private static boolean holdsNonSlowItem(Player p) {
        Material a = p.getInventory().getItemInMainHand().getType();
        Material b = p.getInventory().getItemInOffHand().getType();
        return a == Material.SHIELD || b == Material.SHIELD || a == Material.SPYGLASS || b == Material.SPYGLASS
                || a == Material.BRUSH || b == Material.BRUSH || a == Material.GOAT_HORN || b == Material.GOAT_HORN;
    }

    /**
     * Hareket checkleri:
     *  - Fly-Gravity: yerden ~1.7 blok yukarida vanilla fizigine uymayan dikey hareket (fly/hover/glide/spider)
     *  - Speed: yerde 0.52, havada/kaygan zeminde 0.85 blok/tick (Speed efekti %20/seviye)
     *  - NoSlow: yemek/icecek/yay kullanirken yavaslamama
     *  - Jesus: su/lav ustunde yururken sabit yukseklik
     *  - InvMove: sandik vb. acikken yurume
     *  - NoFall takibi (degerlendirme fallTick'te)
     */
    private void movementChecks(Player p, PlayerData d, Location to, long now, double h, double dy, double prevDy) {
        boolean air = clearlyAirborne(to);
        Material below = to.clone().subtract(0, 0.1, 0).getBlock().getType();
        if (isSlippery(below)) d.slipperyUntil = now + 1500;
        boolean slippery = now < d.slipperyUntil;

        trackFall(p, d, to, now, air, below);

        boolean exempt = p.getAllowFlight() || p.isFlying() || p.isInsideVehicle() || p.isRiptiding()
                || now - d.lastVelocity < 2500 || now - d.lastBoost < 2500
                || p.hasPotionEffect(PotionEffectType.LEVITATION) || p.hasPotionEffect(PotionEffectType.SLOW_FALLING);
        if (exempt) {
            d.flyStreak = 0;
            d.speedStreak = 0;
            d.airTicks = 0;
            d.noSlowStreak = 0;
            d.jesusStreak = 0;
            d.invMoveStreak = 0;
            return;
        }

        // --- Fly-Gravity
        if (vm.enabled(Check.FLY_GRAVITY)) {
            if (air) {
                d.airTicks++;
                if (d.airTicks >= 3) {
                    double pred = (prevDy - 0.08) * 0.98;
                    if (dy - pred > 0.04 && p.getInventory().getItemInMainHand().getType() != Material.MACE) {
                        if (++d.flyStreak >= vm.flyStreak) {
                            if (hasEntitySupport(p)) {
                                d.flyStreak = 0;            // bot/vagon/shulker uzerinde duruyor
                            } else {
                                vm.flag(p, Check.FLY_GRAVITY, 2.0, String.format(Locale.ROOT,
                                        "dy=%.3f beklenen=%.3f havada=%d tick", dy, pred, d.airTicks));
                                d.flyStreak = vm.flyStreak / 2;
                            }
                        }
                    } else {
                        d.flyStreak = Math.max(0, d.flyStreak - 1);
                    }
                }
            } else {
                d.airTicks = 0;
                d.flyStreak = 0;
            }
        }

        PotionEffect se = p.getPotionEffect(PotionEffectType.SPEED);
        double scale = 1.0 + 0.2 * (se == null ? 0 : se.getAmplifier() + 1);
        boolean inWater = p.isInWater() || p.isSwimming();
        boolean afterGlide = now - d.lastGlide < 2500;     // elytra inisinden sonra momentum

        // --- Speed
        //  yerde : son 8 olayin ORTALAMA hizi (vanilla bunnyhop'un tek tick sicramalari yanlis flag vermesin)
        //  havada/kaygan zeminde : tek olay siniri speed-max
        if (vm.enabled(Check.SPEED) && !inWater && !afterGlide) {
            d.hWindow.addLast(h);
            if (d.hWindow.size() > 8) d.hWindow.removeFirst();
            boolean bad = false;
            String detail = "";
            if (air || slippery) {
                double limit = vm.speedMax * scale;
                if (h > limit) {
                    bad = true;
                    detail = String.format(Locale.ROOT, "hiz=%.2f limit=%.2f b/t", h, limit);
                }
            } else if (d.hWindow.size() == 8) {
                int lvl = se == null ? 0 : se.getAmplifier() + 1;
                double limit = vm.speedGroundMax + 0.02 * lvl;
                double avg = MathUtil.mean(d.hWindow);
                if (avg > limit) {
                    bad = true;
                    detail = String.format(Locale.ROOT, "yerde ort. hiz=%.2f limit=%.2f b/t", avg, limit);
                }
            }
            if (bad) {
                if (++d.speedStreak >= 4) {
                    vm.flag(p, Check.SPEED, 2.0, detail);
                    d.speedStreak = 2;
                }
            } else {
                d.speedStreak = Math.max(0, d.speedStreak - 1);
            }
        } else {
            d.speedStreak = 0;
            d.hWindow.clear();
        }

        // --- NoSlow
        if (vm.enabled(Check.NOSLOW)) {
            if (p.isHandRaised() && !holdsNonSlowItem(p) && !air && !slippery && !inWater && !afterGlide && h > 0.17 * scale) {
                if (++d.noSlowStreak >= 6) {
                    vm.flag(p, Check.NOSLOW, 2.0, String.format(Locale.ROOT, "esya kullanirken hiz=%.2f b/t", h));
                    d.noSlowStreak = 3;
                }
            } else {
                d.noSlowStreak = Math.max(0, d.noSlowStreak - 1);
            }
        }

        // --- Jesus: ayaklar suyun/lavin hemen ustunde (altinda 2 blok sivi), basin disarida, yukseklik sabit
        if (vm.enabled(Check.JESUS)) {
            Material feet = to.getBlock().getType();
            Material below2 = to.clone().subtract(0, 1.1, 0).getBlock().getType();
            if (feet.isAir() && isFluid(below) && isFluid(below2) && !p.isSwimming() && Math.abs(dy) < 0.01 && h > 0.15) {
                if (++d.jesusStreak >= 8) {
                    vm.flag(p, Check.JESUS, 2.0, String.format(Locale.ROOT, "sivi ustunde yuruyor hiz=%.2f", h));
                    d.jesusStreak = 4;
                }
            } else {
                d.jesusStreak = 0;
            }
        }

        // --- InvMove: sandik/firin vb. acikken yurume (momentum 1.5 sn icinde biter)
        if (vm.enabled(Check.INVMOVE)) {
            InventoryType it = p.getOpenInventory().getType();
            if (it != InventoryType.CRAFTING && it != InventoryType.CREATIVE && now - d.invChange > 1500
                    && !air && !slippery && !inWater && h > 0.12) {
                if (++d.invMoveStreak >= 8) {
                    vm.flag(p, Check.INVMOVE, 2.0, "envanter (" + it.name() + ") acikken yuruyor");
                    d.invMoveStreak = 4;
                }
            } else {
                d.invMoveStreak = 0;
            }
        }
    }

    /** Dusus tepe noktasini takip eder; yumusak olmayan zemine 5+ blok dusup inildiginde degerlendirme baslatir. */
    private void trackFall(Player p, PlayerData d, Location to, long now, boolean air, Material below) {
        if (air) {
            d.fallPeakY = d.wasAirborne ? Math.max(d.fallPeakY, to.getY()) : to.getY();
            d.wasAirborne = true;
        } else if (d.wasAirborne) {
            d.wasAirborne = false;
            double drop = d.fallPeakY - to.getY();
            Material feet = to.getBlock().getType();
            boolean soft = isSoftLanding(feet) || isSoftLanding(below) || p.isInWater();
            if (drop >= 5.0 && !soft) {
                d.landAt = now;
                d.landDrop = drop;
            }
        }
    }

    /** NoFall degerlendirmesi: inisten 0.7 sn sonra dusus hasari olayi gelmediyse. (LeoparAC.tick'ten cagrilir) */
    public static void fallTick(ViolationManager vm, Player p, PlayerData d, long now) {
        if (d.landAt == 0 || now - d.landAt < 700) return;
        long landed = d.landAt;
        double drop = d.landDrop;
        d.landAt = 0;
        if (!vm.enabled(Check.NOFALL) || !vm.shouldCheck(p)) return;
        if (d.lastFallDamage >= landed - 400) return;                      // hasar alinmis
        if (p.isInvulnerable() || p.isInWater() || p.isInsideVehicle() || p.isGliding() || p.getAllowFlight()) return;
        if (now - d.lastVelocity < 3500 || now - d.lastBoost < 3500 || now - d.lastTeleport < 3500) return;
        for (PotionEffect e : p.getActivePotionEffects()) {
            String n = String.valueOf(e.getType()).toUpperCase(Locale.ROOT);
            if (n.contains("RESIST") || n.contains("SLOW_FALL") || n.contains("LEVIT") || n.contains("JUMP")) return;
        }
        vm.flag(p, Check.NOFALL, 2.0, String.format(Locale.ROOT, "dusus=%.1f blok, hasar yok", drop));
    }

    /** Timer: 5 saniyelik pencerede saniyedeki hareket paketi sayisi (vanilla en fazla 20). */
    private void timerCheck(Player p, PlayerData d, long now) {
        if (!vm.enabled(Check.TIMER)) return;
        if (d.timerStart == 0) {
            d.timerStart = now;
            d.timerCount = 0;
        }
        d.timerCount++;
        long el = now - d.timerStart;
        if (el >= 5000) {
            if (el <= 7000 && now - d.lastTeleport > 6000) {
                double rate = d.timerCount * 1000.0 / el;
                if (rate > vm.timerMaxRate) {
                    if (++d.timerBad >= 2) {
                        vm.flag(p, Check.TIMER, 2.0, String.format(Locale.ROOT, "%.1f paket/sn (vanilla ~20)", rate));
                        d.timerBad = 1;
                    }
                } else {
                    d.timerBad = 0;
                }
            }
            d.timerStart = now;
            d.timerCount = 0;
        }
    }

    /** Katilimdan 3 sn sonra istemci markasi: bilinen ucretsiz hile istemcisi adlari icin yetkililere BILGI (ban yok). */
    private void brandCheck(Player p) {
        if (!p.isOnline() || !vm.brandWatch) return;
        String brand = p.getClientBrandName();
        if (brand == null) return;
        vm.log("BRAND | " + p.getName() + " | " + brand);
        String low = brand.toLowerCase(Locale.ROOT);
        for (String sb : vm.suspiciousBrands) {
            if (!sb.isEmpty() && low.contains(sb.toLowerCase(Locale.ROOT))) {
                vm.notifyStaff("&e" + p.getName() + " &7istemci markasi supheli: &c" + brand + " &8(ban yok, sadece bilgi; marka sahte olabilir)");
                vm.discord().status("Supheli istemci markasi: " + p.getName() + " -> " + brand);
                return;
            }
        }
    }

    private static final double[][] FOOT_OFFSETS = {{0, 0}, {0.3, 0.3}, {0.3, -0.3}, {-0.3, 0.3}, {-0.3, -0.3}};

    /** Ayaklarin altinda 1.6 blok boyunca hic blok yok mu? (su, merdiven, orumcek agi vb. hepsi 'blok' sayilir) */
    private static boolean clearlyAirborne(Location l) {
        World w = l.getWorld();
        if (w == null) return false;
        for (double yo : new double[]{-0.1, -0.6, -1.1, -1.6}) {
            int by = (int) Math.floor(l.getY() + yo);
            for (double[] o : FOOT_OFFSETS) {
                int bx = (int) Math.floor(l.getX() + o[0]);
                int bz = (int) Math.floor(l.getZ() + o[1]);
                if (!w.isChunkLoaded(bx >> 4, bz >> 4)) return false;
                if (!w.getBlockAt(bx, by, bz).getType().isAir()) return false;
            }
        }
        return true;
    }

    private static boolean hasEntitySupport(Player p) {
        for (Entity e : p.getNearbyEntities(1.5, 2.5, 1.5)) {
            if (e instanceof Vehicle || e instanceof Shulker) return true;
        }
        return false;
    }

    private void rotationChecks(Player p, PlayerData d, Location from, Location to, long now) {
        boolean combat = now - d.lastAttack < 3000;
        double dyaw = MathUtil.normYaw(to.getYaw() - from.getYaw());
        double dpitch = to.getPitch() - from.getPitch();
        if (Math.hypot(dyaw, dpitch) > 25.0) d.fastRotUntil = now + 400;   // hizli donus (spin/flick) penceresi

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
        if (h > vm.elytraMaxSpeed && now - d.lastVelocity >= 2500) {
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
            if (++d.riseTicks >= 10) {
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
        d.kbMag = 0;
        d.wasAirborne = false;
        d.landAt = 0;
        d.timerStart = 0;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        vm.data(e.getPlayer()).lastTeleport = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBoost(PlayerElytraBoostEvent e) {
        vm.data(e.getPlayer()).lastBoost = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVelocity(PlayerVelocityEvent e) {
        Player p = e.getPlayer();
        PlayerData d = vm.data(p);
        long now = System.currentTimeMillis();
        d.lastVelocity = now;
        Vector v = e.getVelocity();
        vm.rec(p.getUniqueId(), String.format(Locale.ROOT, "V,%d,%.4f,%.4f,%.4f", now, v.getX(), v.getY(), v.getZ()));

        double h0 = Math.hypot(v.getX(), v.getZ());
        if (h0 < 0.2 || !vm.enabled(Check.VELOCITY) || !vm.shouldCheck(p)) return;
        double ux = v.getX() / h0;
        double uz = v.getZ() / h0;
        if (!kbEligible(p, d, now, ux, uz)) {
            d.kbMag = 0;
            return;
        }
        d.kbX = ux;
        d.kbZ = uz;
        d.kbMag = h0;
        d.kbStart = now + Math.max(0, p.getPing() - 60);
        d.kbEnd = d.kbStart + 450;
        d.kbBest = -10.0;
        d.kbSamples = 0;
    }

    /** Knockback'in engellenebilecegi durumlar (su, orumcek agi, duvar, ucus vb.) disarida birakilir. */
    private boolean kbEligible(Player p, PlayerData d, long now, double ux, double uz) {
        if (now - d.lastTeleport < 1500 || now - d.lastBoost < 1500) return false;
        if (p.isGliding() || p.isFlying() || p.getAllowFlight() || p.isInsideVehicle()) return false;
        if (p.isInWater() || p.isBlocking() || p.isDead() || p.isSleeping()) return false;
        Location l = p.getLocation();
        for (double dy : new double[]{0.0, 1.0}) {
            Material m = l.clone().add(0, dy, 0).getBlock().getType();
            if (m == Material.COBWEB || m == Material.LAVA || m == Material.POWDER_SNOW || m == Material.SWEET_BERRY_BUSH
                    || m == Material.SCAFFOLDING || m == Material.HONEY_BLOCK || Tag.CLIMBABLE.isTagged(m)) return false;
        }
        Vector dir = new Vector(ux, 0, uz);
        for (double h : new double[]{0.3, 1.2}) {
            Location start = l.clone().add(0, h, 0);
            if (p.getWorld().rayTraceBlocks(start, dir, 1.5, FluidCollisionMode.NEVER, true) != null) return false;
        }
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        PlayerData d = vm.data(e.getPlayer());
        if (vm.discord().isEnabled()) vm.discord().join(vm.discord().snap(e.getPlayer(), d));
        final Player joined = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(vm.plugin(), () -> brandCheck(joined), 60L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        PlayerData d = vm.data(p);
        if (vm.discord().isEnabled()) {
            vm.discord().quit(vm.discord().snap(p, d), System.currentTimeMillis() - d.joinTime, d.alertCount, vm.vlSummary(d));
        }
        vm.remove(p.getUniqueId());
    }
}
