package org.rassvet.create_echo_radars.client;

public enum SideScanDataPosition {
    BOTTOM,
    TOP,
    RIGHT,
    LEFT;

    public boolean alongX() {
        return this == LEFT || this == RIGHT;
    }

    public boolean newestAtMinimum(boolean mirrored) {
        // Local z increases down the monitor face. A horizontal mirror must not
        // move the configured time axis to the opposite edge.
        return alongX() ? (this == LEFT) != mirrored : this == TOP;
    }
}
