package com.leopar.ac;

/**
 * Tum kontroller. punishName, acpunish.sk'ye ikinci arguman olarak gider (bosluk icermemeli).
 */
public enum Check {
    REACH("reach", "KillAura-Reach", 3, 10, 0.20, true),
    ANGLE("angle", "KillAura-Angle", 3, 10, 0.20, true),
    WALL("wall", "KillAura-Wall", 2, 6, 0.15, true),
    MULTI("multi", "KillAura-Multi", 3, 9, 0.30, true),
    NOSWING("noswing", "KillAura-NoSwing", 3, 8, 0.30, true),
    INVENTORY("inventory", "KillAura-Inventory", 3, 7, 0.20, true),
    AIM_LOCK("aimlock", "KillAura-AimLock", 3, 8, 0.15, true),
    AIM_SMOOTH("aimsmooth", "KillAura-Smooth", 3, 9, 0.20, false),
    AIM_SNAP("aimsnap", "KillAura-Snap", 3, 8, 0.20, false),
    // Hedefe orantili (lerp) donus imzasi: Leopar Client aura
    AIM_LERP("aimlerp", "KillAura-Lerp", 2, 6, 0.10, true),
    // Mac trackpad vb. kullanicilarda yanlis pozitif verebilir: varsayilan sadece uyari
    AIM_GCD("aimgcd", "Aim-GCD", 4, 14, 0.05, false),
    AUTOCLICK_CPS("autoclick-cps", "AutoClicker-CPS", 5, 14, 0.50, false),
    AUTOCLICK_PATTERN("autoclick-pattern", "AutoClicker-Pattern", 3, 8, 0.10, false),
    ELYTRA_AIM("elytra-aim", "ElytraTarget-Aim", 3, 8, 0.15, false),
    ELYTRA_TRACK("elytra-track", "ElytraTarget-Track", 3, 8, 0.20, true),
    ELYTRA_SPEED("elytra-speed", "ElytraFly-Speed", 3, 8, 0.30, true),
    ELYTRA_HOVER("elytra-hover", "ElytraFly-Hover", 3, 8, 0.30, true),
    CRITICALS("criticals", "Criticals", 3, 8, 0.20, false),
    // Birden fazla zayif kanitin birlesimi (dogrudan flag edilmez, ceza ismi olarak kullanilir)
    // Anti-knockback: sert vurusa tepki vermeyen oyuncu (deneysel, varsayilan sadece uyari)
    VELOCITY("velocity", "Velocity", 3, 8, 0.20, false),
    CORRELATION("correlation", "KillAura-Korelasyon", 1, 1, 0.0, true);

    public final String id;
    public final String punishName;
    public final double alertVl;
    public final double punishVl;
    public final double decayPerSecond;
    public final boolean punishable;

    Check(String id, String punishName, double alertVl, double punishVl, double decayPerSecond, boolean punishable) {
        this.id = id;
        this.punishName = punishName;
        this.alertVl = alertVl;
        this.punishVl = punishVl;
        this.decayPerSecond = decayPerSecond;
        this.punishable = punishable;
    }
}
