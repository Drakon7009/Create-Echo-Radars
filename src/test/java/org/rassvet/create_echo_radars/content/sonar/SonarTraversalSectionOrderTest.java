package org.rassvet.create_echo_radars.content.sonar;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SonarTraversalSectionOrderTest {
    private record Section(int x, int y, int z) {}

    @Test
    void visitsEachSectionOnceInVoxelOrderAtObliqueAndTiedCrossings() {
        Random random = new Random(671983);
        for (int i = 0; i < 2048; i++) {
            double ox = (i % 2 == 0 ? 29_990_000 : -29_990_000) + (i % 3 == 0 ? 0 : .5);
            double oy = i % 3 == 0 ? -16 : 15.5;
            double oz = -ox;
            double dx = random.nextDouble(-1, 1);
            double dy = i % 4 == 0 ? dx : random.nextDouble(-1, 1);
            double dz = i % 4 == 0 ? -dx : i % 4 == 1 ? 0 : random.nextDouble(-1, 1);
            double start = i % 5 == 0 ? 0 : random.nextDouble(24);
            double end = start + random.nextDouble(512);
            List<Section> expected = new ArrayList<>();
            ReferenceVoxelDda.traceCells(ox, oy, oz, dx, dy, dz, start, end, (x, y, z, d, incidence) -> {
                Section section = new Section(x >> 4, y >> 4, z >> 4);
                if (expected.isEmpty() || !expected.getLast().equals(section)) expected.add(section);
                return true;
            });
            List<Section> actual = new ArrayList<>();
            SonarSectionSkippingDda.trace(ox, oy, oz, dx, dy, dz, start, end,
                    new SonarSectionSkippingDda.Visitor() {
                        public boolean skipSection(int x, int y, int z) {
                            actual.add(new Section(x, y, z));
                            return ((x + y + z) & 3) != 0;
                        }

                        public boolean visit(int x, int y, int z, double distance, double incidence) {
                            assertEquals(new Section(x >> 4, y >> 4, z >> 4), actual.getLast());
                            return true;
                        }
                    });
            assertEquals(expected, actual);
        }
    }
}
