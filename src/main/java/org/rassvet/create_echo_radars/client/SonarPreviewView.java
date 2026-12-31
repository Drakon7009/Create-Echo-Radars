package org.rassvet.create_echo_radars.client;

/** Client-only camera. Its rotation never changes the sonar's actual bearing or tilt. */
final class SonarPreviewView {
    static final int CONTROLS_WIDTH = 225;
    static final int FULL_WIDTH = 162;
    private static final int MIN_WIDTH = 80;
    private static final float DEFAULT_PITCH = 26;
    private float yaw;
    private float pitch = DEFAULT_PITCH;

    static int widthFor(int screenWidth) {
        int available = screenWidth - CONTROLS_WIDTH - 8;
        return available < MIN_WIDTH ? 0 : Math.min(available, FULL_WIDTH);
    }

    void drag(double deltaX, double deltaY) {
        yaw = (float) ((yaw + deltaX * 1.5) % 360);
        pitch = (float) Math.clamp(pitch - deltaY, -89, 89);
    }

    void reset() {
        yaw = 0;
        pitch = DEFAULT_PITCH;
    }

    boolean rotated() {
        return yaw != 0 || pitch != DEFAULT_PITCH;
    }

    float yaw() {
        return yaw;
    }

    float pitch() {
        return pitch;
    }
}
