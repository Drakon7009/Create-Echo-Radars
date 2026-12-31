package org.rassvet.create_echo_radars.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SideScanDataPositionTest {
    @Test
    void newestRowStaysOnTheChosenScreenEdgeWithAndWithoutMirror() {
        for (var edge : SideScanDataPosition.values()) {
            for (boolean mirror : new boolean[]{true, false}) {
                boolean first = edge.newestAtMinimum(mirror);
                if (edge.alongX() && mirror) first = !first;
                assertEquals(edge == SideScanDataPosition.TOP || edge == SideScanDataPosition.LEFT,
                        first, edge.name());
                assertEquals(edge == SideScanDataPosition.LEFT || edge == SideScanDataPosition.RIGHT, edge.alongX());
            }
        }
    }
}
