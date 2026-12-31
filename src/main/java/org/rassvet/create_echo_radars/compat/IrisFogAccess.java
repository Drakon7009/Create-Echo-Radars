package org.rassvet.create_echo_radars.compat;

import net.neoforged.fml.loading.LoadingModList;

import java.util.concurrent.atomic.AtomicBoolean;

/** Optional Iris accessors. Each mixin caches the result on its program instance. */
public final class IrisFogAccess {
    private static final AtomicBoolean WARNED = new AtomicBoolean();

    private IrisFogAccess() {}

    public static boolean enabled() {
        return Environment.ENABLED;
    }

    private static final class Environment {
        // Iris opens a preselected pack in the Minecraft constructor, before ModList exists.
        // FML has already finished discovery and installed this list before applying mixins.
        private static final boolean ENABLED = hasSubmarineSupport(LoadingModList.get());
    }

    static boolean hasSubmarineSupport(LoadingModList mods) {
        return mods != null && mods.getModFileById("create_submarine") != null
                && mods.getModFileById("sable") != null;
    }

    public static String sourceName(Object source) {
        Object name = read(source, "getName");
        return name instanceof String value ? value : "";
    }

    public static int programId(Object program) {
        Object id = read(program, "getProgramId");
        return id instanceof Integer value && value > 0 ? value : -1;
    }

    private static Object read(Object object, String method) {
        try {
            return object.getClass().getMethod(method).invoke(object);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            if (WARNED.compareAndSet(false, true)) {
                System.getLogger(IrisFogAccess.class.getName()).log(System.Logger.Level.WARNING,
                        "Iris fog hook unavailable for " + object.getClass().getName() + "." + method, error);
            }
            return null;
        }
    }
}
