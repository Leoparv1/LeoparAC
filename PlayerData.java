package com.leopar.ac;

import org.bukkit.entity.Entity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;

public final class PlayerData {
    public record Snap(long time, BoundingBox box) {}

    /** Tiklama aninda rotasyon henuz sunucuya gelmedi: Angle kontrolu sonraki pakete ertelenir. */
    public record PendAngle(long time, List<BoundingBox> boxes, Vector eye, Vector prevEye, float yaw0, float pitch0) {}

    public final UUID uuid;
    public final long joinTime = System.currentTimeMillis();

    // ihlal durumu
    public final EnumMap<Check, Double> vl = new EnumMap<>(Check.class);
    public final EnumMap<Check, Long> lastAlert = new EnumMap<>(Check.class);
    public long lastPunish;
    public int alertCount;
    public final ArrayDeque<String> recentAlerts = new ArrayDeque<>();
    public long cancelUntil;
    public long banFirst;
    // hareket / ucretsiz hile checkleri
    public final ArrayDeque<Double> hWindow = new ArrayDeque<>();
    public int noSlowStreak;
    public int jesusStreak;
    public int invMoveStreak;
    public long slipperyUntil;
    public long lastGlide;
    public long timerStart;
    public int timerCount;
    public int timerBad;
    public boolean wasAirborne;
    public double fallPeakY;
    public long landAt;
    public double landDrop;
    public long lastFallDamage;
    public final ArrayDeque<Long> breakStamps = new ArrayDeque<>();
    public final ArrayDeque<Long> placeStamps = new ArrayDeque<>();
    public final ArrayDeque<Long> clickStamps = new ArrayDeque<>();
    // anti auto-totem
    public long lastPop;
    public boolean popEquipped;
    public int totemHits;
    public long totemBlockUntil;
    public long lastTotemWarn;
    public int flyStreak;
    public int speedStreak;
    public int airTicks;
    public PendAngle pendAngle;
    public long fastRotUntil;
    public long unstableUntil;
    public long invChange;
    public final ArrayDeque<Integer> pingSamples = new ArrayDeque<>();
    public boolean bypass;
    public long nextPermCheck;

    // genel
    public long lastTeleport;
    public long lastBoost;
    public long lastVelocity;

    // rotasyon
    public final float[] rotYaw = new float[3];
    public final float[] rotPitch = new float[3];
    public int rotCount;
    public final ArrayDeque<Double> pitchSamples = new ArrayDeque<>();
    public final ArrayDeque<Double> yawDeltas = new ArrayDeque<>();
    public double snapDelta;
    public long snapTime;

    // hareket / elytra
    public double hSpeed;
    public double ySpeed;
    public Vector prevEye;
    public int hoverTicks;
    public int riseTicks;
    public int trackTicks;
    public int trackTargetId = -1;
    public Vector lastLos;
    public int lerpStreak;
    public double lerpLag;
    public List<Entity> cands;
    public long candTime;

    // savas
    public long lastAttack;
    public int lastTargetId = -1;
    public final ArrayDeque<long[]> recentTargets = new ArrayDeque<>();
    public final ArrayDeque<Double> aimErrors = new ArrayDeque<>();
    public final ArrayDeque<Double> elytraAimErrors = new ArrayDeque<>();
    public long lastAimRecord;
    public double critBuffer;
    public final ArrayDeque<Long> attackStamps = new ArrayDeque<>();
    public final ArrayDeque<Long> swingStamps = new ArrayDeque<>();

    // tiklama
    public boolean digging;
    public long lastSwing;
    public double lastClickT;
    public final ArrayDeque<Integer> clickTicks = new ArrayDeque<>();

    // velocity (anti-knockback)
    public double kbX;
    public double kbZ;
    public double kbMag;
    public long kbStart;
    public long kbEnd;
    public double kbBest;
    public int kbSamples;
    public Vector lastTickPos;

    public final ArrayDeque<Double> clicks = new ArrayDeque<>();
    public final ArrayDeque<Double> clickIntervals = new ArrayDeque<>();

    // hedef olarak konum gecmisi (lag compensation)
    public final ArrayDeque<Snap> history = new ArrayDeque<>();

    public PlayerData(UUID uuid) {
        this.uuid = uuid;
    }

    public void addRecent(String line) {
        recentAlerts.addLast(line);
        while (recentAlerts.size() > 10) recentAlerts.removeFirst();
    }

    public void pushRot(float yaw, float pitch) {
        rotYaw[2] = rotYaw[1];
        rotPitch[2] = rotPitch[1];
        rotYaw[1] = rotYaw[0];
        rotPitch[1] = rotPitch[0];
        rotYaw[0] = yaw;
        rotPitch[0] = pitch;
        rotCount++;
    }

    public void resetElytra() {
        hoverTicks = 0;
        riseTicks = 0;
        trackTicks = 0;
        trackTargetId = -1;
        lastLos = null;
        elytraAimErrors.clear();
    }
}
