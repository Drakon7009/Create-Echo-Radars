package org.rassvet.create_echo_radars.compat;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

final class DeepSeasHullProtectionTest {
    @Test
    void replacesHullPropertyWithPressureImmuneValues() {
        Optional<?> result = DeepSeasHullProtection.makePressureImmune(
                Optional.of(new TestHullProperty(12, 0.75f)));

        TestHullProperty property = (TestHullProperty) result.orElseThrow();
        assertEquals(Integer.MAX_VALUE, property.maxWaterDepth());
        assertEquals(0.0f, property.implosionChance());
    }

    @Test
    void reusesTheImmutablePressureImmuneProperty() {
        Optional<?> first = DeepSeasHullProtection.makePressureImmune(
                Optional.of(new TestHullProperty(12, 0.75f)));
        Optional<?> second = DeepSeasHullProtection.makePressureImmune(
                Optional.of(new TestHullProperty(30, 0.25f)));

        assertSame(first.orElseThrow(), second.orElseThrow());
    }

    @Test
    void leavesAnEmptyPropertyUnchanged() {
        DeepSeasHullProtection.makePressureImmune(Optional.of(new TestHullProperty(10, 0.1f)));
        Optional<?> empty = Optional.empty();
        assertSame(empty, DeepSeasHullProtection.makePressureImmune(empty));
        assertSame(empty, DeepSeasHullProtection.increaseSonarDepth(empty));
    }

    @Test
    void increasesSonarDepthAndPreservesImplosionChance() {
        Optional<?> result = DeepSeasHullProtection.increaseSonarDepth(
                Optional.of(new TestHullProperty(46, 0.35f)));
        TestHullProperty property = (TestHullProperty) result.orElseThrow();
        assertEquals(512, property.maxWaterDepth());
        assertEquals(0.35f, property.implosionChance());
    }

    @Test
    void preservesHigherConfiguredDepth() {
        Optional<?> original = Optional.of(new TestHullProperty(800, 0.2f));
        assertSame(original, DeepSeasHullProtection.increaseSonarDepth(original));
    }

    @Test
    void adjustsOnlyShallowRecordsAndFollowsChangedRuntimeMultipliers() {
        Optional<?> shallow = Optional.of(new TestHullProperty(60, 0.2f));
        Optional<?> first = DeepSeasHullProtection.increaseSonarDepth(shallow);
        assertSame(first, DeepSeasHullProtection.increaseSonarDepth(shallow));
        assertSame(first, DeepSeasHullProtection.increaseSonarDepth(
                Optional.of(new TestHullProperty(120, 0.2f))));
        Optional<?> atLimit = Optional.of(new TestHullProperty(512, 0.2f));
        assertSame(atLimit, DeepSeasHullProtection.increaseSonarDepth(atLimit));
        assertEquals(new TestHullProperty(512, 0.8f), DeepSeasHullProtection.increaseSonarDepth(
                Optional.of(new TestHullProperty(120, 0.8f))).orElseThrow());
        assertEquals(new TestHullProperty(512, 0.2f),
                DeepSeasHullProtection.increaseSonarDepth(shallow).orElseThrow());
        assertEquals(new TestHullProperty(60, 0.2f), shallow.orElseThrow());
    }

    @Test
    void cachesAreIndependentForEachPropertyClass() {
        var first = Optional.of(new TestHullProperty(30, 0.1f));
        var second = Optional.of(new AlternateHullProperty(30, 0.1f));
        var immune = DeepSeasHullProtection.makePressureImmune(first);
        assertEquals(new AlternateHullProperty(Integer.MAX_VALUE, 0.0f),
                DeepSeasHullProtection.makePressureImmune(second).orElseThrow());
        assertSame(immune, DeepSeasHullProtection.makePressureImmune(first));
        assertEquals(new TestHullProperty(512, 0.1f),
                DeepSeasHullProtection.increaseSonarDepth(first).orElseThrow());
        assertEquals(new AlternateHullProperty(512, 0.1f),
                DeepSeasHullProtection.increaseSonarDepth(second).orElseThrow());
    }

    @Test
    void unknownPropertiesCannotConsumeOrDisableAValidConfiguration() {
        var wrong = Optional.of("unknown");
        var extended = Optional.of(new ExtendedHullProperty(80, 0.1f, 27));
        var valid = Optional.of(new AlternateHullProperty(80, 0.7f));
        for (var input : java.util.List.of(wrong, extended)) {
            assertSame(input, DeepSeasHullProtection.makePressureImmune(input));
            assertSame(input, DeepSeasHullProtection.increaseSonarDepth(input));
            assertEquals(new AlternateHullProperty(Integer.MAX_VALUE, 0.0f),
                    DeepSeasHullProtection.makePressureImmune(valid).orElseThrow());
            assertEquals(new AlternateHullProperty(512, 0.7f),
                    DeepSeasHullProtection.increaseSonarDepth(valid).orElseThrow());
        }
    }

    @Test
    void rejectedConstructorDoesNotDisableOtherValuesOrOtherOperations() {
        var rejected = Optional.of(new RestrictedHullProperty(12, 0.5f));
        assertSame(rejected, DeepSeasHullProtection.makePressureImmune(rejected));
        assertSame(rejected, DeepSeasHullProtection.increaseSonarDepth(rejected));
        var accepted = Optional.of(new RestrictedHullProperty(12, 0.25f));
        assertEquals(new RestrictedHullProperty(512, 0.25f),
                DeepSeasHullProtection.increaseSonarDepth(accepted).orElseThrow());
        assertSame(accepted, DeepSeasHullProtection.makePressureImmune(accepted));
    }

    public record TestHullProperty(int maxWaterDepth, float implosionChance) {}
    public record AlternateHullProperty(int maxWaterDepth, float implosionChance) {}
    public record ExtendedHullProperty(int maxWaterDepth, float implosionChance, int extra) {
        public ExtendedHullProperty(int maxWaterDepth, float implosionChance) {
            this(maxWaterDepth, implosionChance, 0);
        }
    }
    public record RestrictedHullProperty(int maxWaterDepth, float implosionChance) {
        public RestrictedHullProperty {
            if (maxWaterDepth > 512 || maxWaterDepth == 512 && implosionChance > 0.25f) {
                throw new IllegalArgumentException("Unsupported depth and chance");
            }
        }
    }
}
