package org.rassvet.create_echo_radars.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class IrisFogAccessTest {
    @Test
    void acceptsOnlyRecognizedPublicGettersAndLiveProgramIds() {
        assertEquals("composite2", IrisFogAccess.sourceName(new Program("composite2", 7)));
        assertEquals(7, IrisFogAccess.programId(new Program("composite2", 7)));
        assertEquals(-1, IrisFogAccess.programId(new Program("composite", 0)));
        assertEquals(-1, IrisFogAccess.programId(new Program("composite", -1)));
        assertEquals("", IrisFogAccess.sourceName(new Program(null, 7)));
    }

    @Test
    void missingChangedOrFailingGettersDoNotDisableTheNextProgram() {
        assertEquals("", IrisFogAccess.sourceName(new Object()));
        assertEquals(-1, IrisFogAccess.programId(new Object()));
        assertEquals("", IrisFogAccess.sourceName(new ChangedProgram()));
        assertEquals(-1, IrisFogAccess.programId(new ChangedProgram()));
        assertEquals(41, IrisFogAccess.programId(new Program("composite", 41)));
    }

    public record Program(String getName, int getProgramId) {}

    public static final class ChangedProgram {
        public int getName() { return 1; }
        public int getProgramId() { throw new IllegalStateException("Disposed"); }
    }
}
