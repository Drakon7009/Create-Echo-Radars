package org.rassvet.create_echo_radars.client;

import net.minecraft.world.phys.Vec3;

/** Two display-referred colours for the line centre and its soft edge. */
public enum SonarGlassColor {
    RED(new Vec3(1, .30, .24), new Vec3(1, .075, .055)),
    AQUA(new Vec3(.36, 1, .96), new Vec3(.02, .72, .94)),
    AMBER(new Vec3(1, .83, .34), new Vec3(1, .41, .05)),
    GREEN(new Vec3(.58, 1, .50), new Vec3(.04, .86, .32)),
    WHITE(new Vec3(.98, .99, 1), new Vec3(.64, .79, .96));

    private final Vec3 core;
    private final Vec3 glow;

    SonarGlassColor(Vec3 core, Vec3 glow) {
        this.core = core;
        this.glow = glow;
    }

    public Vec3 core() { return core; }
    public Vec3 glow() { return glow; }
}
