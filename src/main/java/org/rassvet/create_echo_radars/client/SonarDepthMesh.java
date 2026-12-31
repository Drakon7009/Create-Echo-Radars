package org.rassvet.create_echo_radars.client;

import org.rassvet.create_echo_radars.content.sonar.EchoSounderDepth;

import java.util.Arrays;

/** The depth surface is immutable for one ping. Coalesce only pixels with identical display colours. */
final class SonarDepthMesh {
    private final EchoSounderDepth.Surface surface;
    private SonarPalette palette;
    private int range;
    private int[] tiles;

    SonarDepthMesh(EchoSounderDepth.Surface surface) {
        this.surface = surface;
    }

    int[] tiles(SonarPalette palette, int range) {
        if (tiles != null && this.palette == palette && this.range == range) return tiles;
        int side = surface.side();
        if (side > 255) throw new IllegalArgumentException("Expected 8-bit depth map bounds");
        int[] pixels = new int[side * side];
        for (int i = 0; i < pixels.length; i++) {
            float depth = surface.depths()[i];
            // Zero marks unobserved cells. All coloured cells have full alpha.
            if (!Float.isNaN(depth)) pixels[i] = palette.color(1 - Math.min(1, depth / range)).opaqueVertexColor();
        }
        // Each tile occupies two ints: four exclusive/inclusive edges and the packed vertex colour.
        int[] output = new int[pixels.length * 2];
        int length = 0;
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                int color = pixels[y * side + x];
                if (color == 0) continue;
                int right = x + 1;
                while (right < side && pixels[y * side + right] == color) right++;
                int top = y + 1;
                rows:
                while (top < side) {
                    for (int i = x; i < right; i++) {
                        if (pixels[top * side + i] != color) break rows;
                    }
                    Arrays.fill(pixels, top * side + x, top * side + right, 0);
                    top++;
                }
                output[length++] = x | right << 8 | y << 16 | top << 24;
                output[length++] = color;
                x = right - 1;
            }
        }
        tiles = length == output.length ? output : Arrays.copyOf(output, length);
        this.palette = palette;
        this.range = range;
        return tiles;
    }

    static int left(int bounds) { return bounds & 255; }
    static int right(int bounds) { return (bounds >>> 8) & 255; }
    static int bottom(int bounds) { return (bounds >>> 16) & 255; }
    static int top(int bounds) { return bounds >>> 24; }
}
