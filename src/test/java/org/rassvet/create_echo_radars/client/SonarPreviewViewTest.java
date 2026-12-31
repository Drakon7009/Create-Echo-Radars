package org.rassvet.create_echo_radars.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SonarPreviewViewTest {
    @Test
    void narrowGuiKeepsAllControlsOnScreenAndShrinksOnlyThePreview() {
        assertEquals(87, SonarPreviewView.widthFor(320));
        assertEquals(162, SonarPreviewView.widthFor(640));
        assertEquals(0, SonarPreviewView.widthFor(260));
        for (int width = 225; width <= 1024; width++) {
            int preview = SonarPreviewView.widthFor(width);
            assertTrue(preview == 0 || preview >= 80 && preview <= 162);
            assertTrue(preview + SonarPreviewView.CONTROLS_WIDTH <= width);
        }
    }

    @Test
    void cameraCanOrbitWithoutFlippingAndResetToOriginalView() {
        SonarPreviewView view = new SonarPreviewView();
        assertFalse(view.rotated());
        view.drag(260, 1000);
        assertEquals(30, view.yaw());
        assertEquals(-89, view.pitch());
        assertTrue(view.rotated());
        view.drag(-40, -1000);
        assertEquals(-30, view.yaw());
        assertEquals(89, view.pitch());
        view.reset();
        assertEquals(0, view.yaw());
        assertEquals(26, view.pitch());
        assertFalse(view.rotated());
    }
}
