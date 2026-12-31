package org.rassvet.create_echo_radars.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.rassvet.create_echo_radars.content.sonar.SideScanGeometry;
import org.rassvet.create_echo_radars.content.sonar.SonarOrientation;
import org.rassvet.create_echo_radars.content.sonar.SonarType;

/** Per-screen angular mesh. Camera motion and shaft rotation only reproject existing vertices. */
final class SonarPreviewBeam {
    private static final int HORIZONTAL = 0xda8cdbff;
    private static final int VERTICAL = 0xdb81eac0;
    private static final int RAY = 0x9cadedd9;
    private int horizontal, vertical, columns, rows;
    private float[] forward, right, up, x, y;

    void draw(Matrix4f matrix, Vec3 origin, SonarOrientation orientation, double length,
              int horizontal, int vertical, int tilt, SonarType type) {
        if (forward == null || this.horizontal != horizontal || this.vertical != vertical) {
            rebuild(horizontal, vertical);
        }
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES,
                DefaultVertexFormat.POSITION_COLOR);
        if (type == SonarType.SIDE_SCAN_D) {
            for (int sign = -1; sign <= 1; sign += 2) {
                Vec3 source = origin.add(orientation.forward().scale(sign * SideScanGeometry.EMITTER_FORWARD_OFFSET));
                SonarOrientation beam = SideScanGeometry.beamOrientation(orientation,
                        sign * SideScanGeometry.CENTER_YAW_DEGREES, tilt);
                drawCone(buffer, matrix, source, beam, length);
            }
        } else {
            drawCone(buffer, matrix, origin, orientation, length);
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }

    private void rebuild(int horizontal, int vertical) {
        this.horizontal = horizontal;
        this.vertical = vertical;
        columns = 1 + Math.max(1, (horizontal + 4) / 5);
        rows = 1 + Math.max(1, (vertical + 4) / 5);
        int size = 1 + columns * rows;
        if (forward == null || forward.length < size) {
            forward = new float[size];
            right = new float[size];
            up = new float[size];
            x = new float[size];
            y = new float[size];
        }
        // Index zero is the transducer. Sample the same yaw and pitch basis as SonarOrientation.direction.
        for (int row = 0; row < rows; row++) {
            double pitch = Math.toRadians(vertical * (row / (rows - 1.0) - 0.5));
            double cosPitch = Math.cos(pitch);
            for (int column = 0; column < columns; column++) {
                int i = 1 + row * columns + column;
                double yaw = Math.toRadians(horizontal * (column / (columns - 1.0) - 0.5));
                forward[i] = (float) (Math.cos(yaw) * cosPitch);
                right[i] = (float) (Math.sin(yaw) * cosPitch);
                up[i] = (float) Math.sin(pitch);
            }
        }
    }

    private void drawCone(BufferBuilder buffer, Matrix4f matrix, Vec3 source, SonarOrientation basis, double length) {
        // The GUI is orthographic. Project the basis once and draw all faces at a stable GUI depth.
        float fx = projectX(matrix, basis.forward()) * (float) length;
        float fy = projectY(matrix, basis.forward()) * (float) length;
        float rx = projectX(matrix, basis.right()) * (float) length;
        float ry = projectY(matrix, basis.right()) * (float) length;
        float ux = projectX(matrix, basis.up()) * (float) length;
        float uy = projectY(matrix, basis.up()) * (float) length;
        x[0] = matrix.m30() + projectX(matrix, source);
        y[0] = matrix.m31() + projectY(matrix, source);
        for (int i = 1; i <= rows * columns; i++) {
            x[i] = x[0] + forward[i] * fx + right[i] * rx + up[i] * ux;
            y[i] = y[0] + forward[i] * fy + right[i] * ry + up[i] * uy;
        }
        int lastRow = 1 + (rows - 1) * columns;
        for (int row = 1; row < rows; row++) {
            int a = 1 + row * columns;
            int b = a + columns - 1;
            triangle(buffer, 0, a - columns, a, 0x3953d69b);
            triangle(buffer, 0, b, b - columns, 0x3956b9cf);
            for (int i = a; i < b; i++) {
                triangle(buffer, i - columns, i, i + 1, 0x203dc69b);
                triangle(buffer, i - columns, i + 1, i + 1 - columns, 0x203dc69b);
            }
        }
        for (int i = 1; i < columns; i++) {
            triangle(buffer, 0, i, i + 1, 0x296bd7ee);
            triangle(buffer, 0, lastRow + i - 1, lastRow + i, 0x2848d6ad);
        }
        for (int i = 1; i < columns; i++) {
            stroke(buffer, i, i + 1, HORIZONTAL);
            stroke(buffer, lastRow + i - 1, lastRow + i, HORIZONTAL);
        }
        for (int i = 1; i < lastRow; i += columns) {
            stroke(buffer, i, i + columns, VERTICAL);
            stroke(buffer, i + columns - 1, i + 2 * columns - 1, VERTICAL);
        }
        stroke(buffer, 0, 1, RAY);
        stroke(buffer, 0, columns, RAY);
        stroke(buffer, 0, lastRow, RAY);
        stroke(buffer, 0, rows * columns, RAY);
    }

    private static float projectX(Matrix4f matrix, Vec3 v) {
        return (float) (matrix.m00() * v.x + matrix.m10() * v.y + matrix.m20() * v.z);
    }

    private static float projectY(Matrix4f matrix, Vec3 v) {
        return (float) (matrix.m01() * v.x + matrix.m11() * v.y + matrix.m21() * v.z);
    }

    private void triangle(BufferBuilder buffer, int a, int b, int c, int color) {
        buffer.addVertex(x[a], y[a], 30).setColor(color);
        buffer.addVertex(x[b], y[b], 30).setColor(color);
        buffer.addVertex(x[c], y[c], 30).setColor(color);
    }

    /** Screen-space width keeps a narrow beam legible on a compact GUI or when viewed edge-on. */
    private void stroke(BufferBuilder buffer, int a, int b, int color) {
        float dx = x[b] - x[a], dy = y[b] - y[a];
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length < 0.001f) return;
        float offsetX = -dy * 0.42f / length, offsetY = dx * 0.42f / length;
        buffer.addVertex(x[a] + offsetX, y[a] + offsetY, 30).setColor(color);
        buffer.addVertex(x[b] + offsetX, y[b] + offsetY, 30).setColor(color);
        buffer.addVertex(x[b] - offsetX, y[b] - offsetY, 30).setColor(color);
        buffer.addVertex(x[a] + offsetX, y[a] + offsetY, 30).setColor(color);
        buffer.addVertex(x[b] - offsetX, y[b] - offsetY, 30).setColor(color);
        buffer.addVertex(x[a] - offsetX, y[a] - offsetY, 30).setColor(color);
    }
}
