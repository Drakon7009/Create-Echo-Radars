package org.rassvet.create_echo_radars.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class IrisStartupTest {
    @Test
    void preselectedShaderPackCanQuerySupportBeforeModConstruction() {
        assertFalse(IrisFogAccess.hasSubmarineSupport(null));
        assertFalse(IrisFogAccess.enabled());
    }
}
