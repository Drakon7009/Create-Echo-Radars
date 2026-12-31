package org.rassvet.create_echo_radars.content.glass;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SonarGlassFloodFillTest {
    @Test void mixedBlocksAndPanesShareFaceConnectedComponent() {
        Set<Long> glass = Set.of(0L, 1L, 2L, 10L); // Types are irrelevant; membership models either block.
        SonarGlassFloodFill.Result result = SonarGlassFloodFill.find(0, glass::contains,
                SonarGlassFloodFillTest::lineNeighbors, 4096);
        assertEquals(Set.of(0L, 1L, 2L), result.nodes());
        assertFalse(result.overflow());
    }

    @Test void splittingCreatesIndependentWindows() {
        Set<Long> glass = Set.of(0L, 1L, 3L, 4L);
        assertEquals(Set.of(0L, 1L), SonarGlassFloodFill.find(0, glass::contains,
                SonarGlassFloodFillTest::lineNeighbors, 4096).nodes());
        assertEquals(Set.of(3L, 4L), SonarGlassFloodFill.find(3, glass::contains,
                SonarGlassFloodFillTest::lineNeighbors, 4096).nodes());
    }

    @Test void limitReportsOverflowWithoutChangingGraph() {
        Set<Long> glass = new HashSet<>();
        for (long i=0;i<6;i++) glass.add(i);
        SonarGlassFloodFill.Result result = SonarGlassFloodFill.find(0, glass::contains,
                SonarGlassFloodFillTest::lineNeighbors, 4);
        assertTrue(result.overflow());
        assertEquals(4, result.nodes().size());
        assertEquals(6, glass.size());
    }

    @Test void sharedHolesAndBackEdgesAreProbedOnlyOnce() {
        Set<Long> checked = new HashSet<>();
        var result = SonarGlassFloodFill.find(0, node -> {
            assertTrue(checked.add(node), "duplicate membership check for " + node);
            return node == 0 || node == 1 || node == -1;
        }, node -> new long[]{0, 1, -1, 0, 7, 7, Long.MIN_VALUE}, 3);
        assertEquals(Set.of(-1L, 0L, 1L, 7L, Long.MIN_VALUE), checked);
        assertEquals(List.of(0L, 1L, -1L), List.copyOf(result.nodes()));
        assertFalse(result.overflow());
        assertThrows(UnsupportedOperationException.class, () -> result.nodes().remove(0L));
    }

    @Test void missingStartNeverRequestsNeighbours() {
        var result = SonarGlassFloodFill.find(12, ignored -> false,
                ignored -> fail("Absent start expanded"), 4096);
        assertTrue(result.nodes().isEmpty());
        assertFalse(result.overflow());
    }

    @Test void builtInLimitIsInclusiveAndOverflowPreservesBfsPrefix() {
        var exact = SonarGlassFloodFill.find(0, n -> n >= 0 && n < 4096,
                SonarGlassFloodFillTest::lineNeighbors, 4096);
        assertFalse(exact.overflow());
        assertEquals(4096, exact.nodes().size());
        var larger = SonarGlassFloodFill.find(0, n -> n >= 0 && n <= 4096,
                SonarGlassFloodFillTest::lineNeighbors, 4096);
        assertTrue(larger.overflow());
        assertEquals(List.copyOf(exact.nodes()), List.copyOf(larger.nodes()));
    }

    @Test void randomizedWindowsMatchReferenceBreadthFirstSearch() {
        var random = new Random(0xEC40);
        for (int trial = 0; trial < 120; trial++) {
            int limit = random.nextInt(1, 150);
            Set<Long> glass = new HashSet<>();
            for (int x = -8; x <= 8; x++) for (int y = -8; y <= 8; y++)
                if (random.nextInt(5) > 0) glass.add((long) x + 64L * y);
            Set<Long> expected = new LinkedHashSet<>();
            ArrayDeque<Long> queue = new ArrayDeque<>();
            if (glass.contains(0L)) {
                expected.add(0L);
                queue.add(0L);
            }
            while (!queue.isEmpty()) for (long next : planeNeighbors(queue.removeFirst()))
                if (glass.contains(next) && expected.add(next)) queue.addLast(next);

            var actual = SonarGlassFloodFill.find(0, glass::contains,
                    SonarGlassFloodFillTest::planeNeighbors, limit);
            assertEquals(expected.stream().limit(limit).toList(), List.copyOf(actual.nodes()));
            assertEquals(expected.size() > limit, actual.overflow());
        }
    }

    private static long[] planeNeighbors(long n) { return new long[]{n - 64, n + 64, n - 1, n + 1}; }

    private static long[] lineNeighbors(long node) { return new long[]{node-1,node+1}; }
}
