package org.rassvet.create_echo_radars.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Creates an immutable Deep Seas hull property without linking against Deep Seas at runtime.
 * The sample value supplied by its getFor method tells us the nested record's actual class.
 */
public final class DeepSeasHullProtection {
    public static final int SONAR_MAX_WATER_DEPTH = 512;
    private static final System.Logger LOGGER = System.getLogger(DeepSeasHullProtection.class.getName());
    private static final ClassValue<Optional<HullType>> TYPES = new ClassValue<>() {
        @Override
        protected Optional<HullType> computeValue(Class<?> type) {
            try {
                // Only reconstruct the known immutable record. A two-argument convenience
                // constructor on a future extended property could silently discard fields.
                var fields = type.getRecordComponents();
                if (fields == null || fields.length != 2
                        || !fields[0].getName().equals("maxWaterDepth") || fields[0].getType() != int.class
                        || !fields[1].getName().equals("implosionChance") || fields[1].getType() != float.class) {
                    LOGGER.log(System.Logger.Level.WARNING, "Unsupported Deep Seas hull property {0}", type.getName());
                    return Optional.empty();
                }
                return Optional.of(new HullType(type.getConstructor(int.class, float.class),
                        fields[0].getAccessor(), fields[1].getAccessor()));
            } catch (ReflectiveOperationException | RuntimeException error) {
                LOGGER.log(System.Logger.Level.WARNING, "Cannot inspect Deep Seas hull property " + type, error);
                return Optional.empty();
            }
        }
    };

    private DeepSeasHullProtection() {}

    public static Optional<?> makePressureImmune(Optional<?> original) {
        if (original.isEmpty()) return original;
        var type = TYPES.get(original.orElseThrow().getClass());
        return type.isPresent() ? type.get().immune(original) : original;
    }

    public static Optional<?> increaseSonarDepth(Optional<?> original) {
        if (original.isEmpty()) return original;
        var type = TYPES.get(original.orElseThrow().getClass());
        return type.isPresent() ? type.get().adjustDepth(original) : original;
    }

    private static final class HullType {
        private final Constructor<?> constructor;
        private final Method depth;
        private final Method chance;
        private final AtomicBoolean warned = new AtomicBoolean();
        private volatile Optional<?> immune;
        private volatile Adjusted last;

        private HullType(Constructor<?> constructor, Method depth, Method chance) {
            this.constructor = constructor;
            this.depth = depth;
            this.chance = chance;
        }

        private Optional<?> immune(Optional<?> original) {
            if (immune == null) {
                synchronized (this) {
                    if (immune == null) {
                        try {
                            immune = Optional.of(constructor.newInstance(Integer.MAX_VALUE, 0.0f));
                        } catch (ReflectiveOperationException | RuntimeException error) {
                            warnOnce(error);
                            immune = Optional.empty();
                        }
                    }
                }
            }
            return immune.isPresent() ? immune : original;
        }

        private Optional<?> adjustDepth(Optional<?> original) {
            Object input = original.orElseThrow();
            Adjusted cached = last;
            // Deep Seas usually reuses a record per block. Runtime multipliers can
            // produce a new one on every lookup, so only reuse matching values.
            if (cached != null && cached.input == input) return cached.result;
            try {
                if ((int) depth.invoke(input) >= SONAR_MAX_WATER_DEPTH) return original;
                float value = (float) chance.invoke(input);
                int bits = Float.floatToRawIntBits(value);
                if (cached != null && cached.chanceBits == bits) return cached.result;
                var result = Optional.of(constructor.newInstance(SONAR_MAX_WATER_DEPTH, value));
                last = new Adjusted(input, bits, result);
                return result;
            } catch (ReflectiveOperationException | RuntimeException error) {
                warnOnce(error);
                return original;
            }
        }

        private void warnOnce(Exception error) {
            if (warned.compareAndSet(false, true)) {
                LOGGER.log(System.Logger.Level.WARNING, "Cannot adapt Deep Seas hull property "
                        + constructor.getDeclaringClass().getName(), error);
            }
        }

        private record Adjusted(Object input, int chanceBits, Optional<?> result) {}
    }
}
