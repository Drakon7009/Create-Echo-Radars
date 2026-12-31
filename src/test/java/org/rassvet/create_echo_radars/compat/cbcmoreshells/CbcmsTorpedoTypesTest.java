package org.rassvet.create_echo_radars.compat.cbcmoreshells;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CbcmsTorpedoTypesTest {
    @Test
    void recognizesCannonAndTubeTorpedoHierarchy() {
        assertTrue(CbcmsTorpedoTypes.matchesHierarchy(List.of(
                "com.cainiao1053.cbcmoreshells.munitions.torpedo_tube.primary_torpedo.PrimaryTorpedoProjectile",
                CbcmsTorpedoTypes.CANNON_TORPEDO_BASE)));
    }

    @Test
    void recognizesRackedTorpedoHierarchy() {
        assertTrue(CbcmsTorpedoTypes.matchesHierarchy(List.of(
                "com.cainiao1053.cbcmoreshells.munitions.racked_projectile.racked_torpedo.RackedTorpedoProjectile",
                CbcmsTorpedoTypes.RACKED_TORPEDO_BASE)));
    }

    @Test
    void matchesForeignTorpedoesButNotTheirOtherMunitions() {
        assertTrue(CbcmsTorpedoTypes.matchesHierarchy(List.of(
                "com.kototop_cmb.createtorpedotroubles.munition.small.torpedo.small_he_torpedo_projectile",
                CbcmsTorpedoTypes.TROUBLES_BASE)));
        assertTrue(CbcmsTorpedoTypes.matchesHierarchy(List.of(CbcmsTorpedoTypes.SEA_BOMB)));
        assertFalse(CbcmsTorpedoTypes.matchesHierarchy(List.of(
                "com.cbc_more_content.munitions.DropBombProjectile",
                "com.kototop_cmb.createtorpedotroubles.munition.small.rocket.small_rocket_projectile",
                "other.mod.TorpedoProjectile")));
    }

    @Test
    void ignoresOtherCbcmsProjectiles() {
        assertFalse(CbcmsTorpedoTypes.matchesHierarchy(List.of(
                "com.cainiao1053.cbcmoreshells.munitions.big_cannon.apbc_shell.APBCShellProjectile",
                "rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile")));
    }
}
