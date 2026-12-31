package org.rassvet.create_echo_radars.compat.cbcmoreshells;

/**
 * Matches exact projectile hierarchies. Optional mods are never loaded by name.
 */
public final class CbcmsTorpedoTypes {
    static final String CANNON_TORPEDO_BASE =
            "com.cainiao1053.cbcmoreshells.munitions.big_cannon.AbstractCannonTorpedoProjectile";
    static final String RACKED_TORPEDO_BASE =
            "com.cainiao1053.cbcmoreshells.munitions.racked_projectile.AbstractRackedTorpedoProjectile";
    static final String TROUBLES_BASE =
            "com.kototop_cmb.createtorpedotroubles.munition.small.torpedo.small_torpedo_projectile";
    static final String SEA_BOMB =
            "com.cbc_more_content.munitions.SeaBombProjectile";
    private static final ClassValue<Boolean> SUPPORTED = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> projectileClass) {
            for (Class<?> type = projectileClass; type != null; type = type.getSuperclass()) {
                if (isTorpedoBase(type.getName())) return true;
            }
            return false;
        }
    };

    private CbcmsTorpedoTypes() {}

    public static boolean isSupported(Class<?> projectileClass) {
        return SUPPORTED.get(projectileClass);
    }

    static boolean matchesHierarchy(Iterable<String> hierarchy) {
        for (String className : hierarchy) {
            if (isTorpedoBase(className)) return true;
        }
        return false;
    }

    private static boolean isTorpedoBase(String className) {
        return CANNON_TORPEDO_BASE.equals(className) || RACKED_TORPEDO_BASE.equals(className)
                || TROUBLES_BASE.equals(className) || SEA_BOMB.equals(className);
    }
}
