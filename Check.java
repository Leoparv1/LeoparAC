package com.leopar.ac;

/**
 * Tum kontroller. punishName, acpunish.sk'ye ikinci arguman olarak gider (bosluk icermemeli).
 */
public enum Check {
    REACH("reach", "KillAura-Reach", 6, 10, 0.20, true, Tier.MEDIUM),
    ANGLE("angle", "KillAura-Angle", 6, 10, 0.20, true, Tier.MEDIUM),
    WALL("wall", "KillAura-Wall", 5, 6, 0.15, true, Tier.MEDIUM),
    MULTI("multi", "KillAura-Multi", 5, 9, 0.30, true, Tier.MEDIUM),
    NOSWING("noswing", "KillAura-NoSwing", 5, 8, 0.30, true, Tier.MEDIUM),
    INVENTORY("inventory", "KillAura-Inventory", 4, 7, 0.20, true, Tier.MEDIUM),
    AIM_LOCK("aimlock", "KillAura-AimLock", 5, 8, 0.15, true, Tier.MEDIUM),
    AIM_SMOOTH("aimsmooth", "KillAura-Smooth", 3, 9, 0.20, true, Tier.WEAK),
    AIM_SNAP("aimsnap", "KillAura-Snap", 3, 8, 0.20, true, Tier.WEAK),
    // Hedefe orantili (lerp) donus imzasi: Leopar Client aura
    AIM_LERP("aimlerp", "KillAura-Lerp", 3, 6, 0.10, true, Tier.STRONG),
    // Mac trackpad vb. kullanicilarda yanlis pozitif verebilir: varsayilan sadece uyari
    AIM_GCD("aimgcd", "Aim-GCD", 4, 14, 0.05, true, Tier.WEAK),
    AUTOCLICK_CPS("autoclick-cps", "AutoClicker-CPS", 12, 14, 0.50, true, Tier.MEDIUM),
    AUTOCLICK_PATTERN("autoclick-pattern", "AutoClicker-Pattern", 3, 8, 0.10, true, Tier.WEAK),
    ELYTRA_AIM("elytra-aim", "ElytraTarget-Aim", 3, 8, 0.15, true, Tier.WEAK),
    ELYTRA_TRACK("elytra-track", "ElytraTarget-Track", 5, 8, 0.20, true, Tier.STRONG),
    ELYTRA_SPEED("elytra-speed", "ElytraFly-Speed", 5, 8, 0.30, true, Tier.MEDIUM),
    ELYTRA_HOVER("elytra-hover", "ElytraFly-Hover", 5, 8, 0.30, true, Tier.MEDIUM),
    CRITICALS("criticals", "Criticals", 3, 8, 0.20, true, Tier.WEAK),
    // Birden fazla zayif kanitin birlesimi (dogrudan flag edilmez, ceza ismi olarak kullanilir)
    // Hareket: havada fizik disi dikey hareket (fly/hover/glide) ve asiri yatay hiz
    FLY_GRAVITY("fly-gravity", "Fly-Gravity", 5, 10, 0.20, true, Tier.MEDIUM),
    SPEED("speed", "Speed", 5, 10, 0.20, true, Tier.MEDIUM),
    // Ucretsiz hile istemcilerinin yaygin modulleri
    HITBOX("hitbox", "Hitbox", 4, 8, 0.30, true, Tier.MEDIUM),
    NOSLOW("noslow", "NoSlow", 5, 10, 0.20, true, Tier.MEDIUM),
    JESUS("jesus", "Jesus", 4, 8, 0.25, true, Tier.MEDIUM),
    TIMER("timer", "Timer", 3, 6, 0.10, true, Tier.MEDIUM),
    NUKER("nuker", "Nuker", 3, 6, 0.30, true, Tier.MEDIUM),
    FASTPLACE("fastplace", "FastPlace", 4, 8, 0.30, true, Tier.WEAK),
    NOFALL("nofall", "NoFall", 3, 6, 0.10, true, Tier.WEAK),
    INVMOVE("invmove", "InvMove", 4, 8, 0.20, true, Tier.WEAK),
    CHESTSTEALER("cheststealer", "ChestStealer", 3, 6, 0.20, true, Tier.WEAK),
    // Anti-knockback: sert vurusa tepki vermeyen oyuncu (deneysel, varsayilan sadece uyari)
    VELOCITY("velocity", "Velocity", 3, 8, 0.20, true, Tier.WEAK),
    CORRELATION("correlation", "KillAura-Korelasyon", 1, 1, 0.0, true, Tier.STRONG);

    public final String id;
    public final String punishName;
    public final double alertVl;
    public final double punishVl;
    public final double decayPerSecond;
    public final boolean punishable;
    public final Tier tier;

    Check(String id, String punishName, double alertVl, double punishVl, double decayPerSecond, boolean punishable, Tier tier) {
        this.id = id;
        this.punishName = punishName;
        this.alertVl = alertVl;
        this.punishVl = punishVl;
        this.decayPerSecond = decayPerSecond;
        this.punishable = punishable;
        this.tier = tier;
    }

    /**
     * Kanit gucu. STRONG: hile istemcisinin kesin imzasi. MEDIUM: guvenilir ama gecikmeden etkilenebilir.
     * WEAK: tek basina yanlis pozitif verebilir; tek basina ASLA uyari/ban uretmez, sadece diger kanitlari destekler.
     */
    public enum Tier { STRONG, MEDIUM, WEAK }
}
