package com.babbur.waypointer.render;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * Projects world-space label anchors with the same extracted projection,
 * hurt-camera tilt, view bob, and view rotation used by the level renderer.
 * Keeping that full transform together prevents HUD labels from sliding away
 * from their world markers while the camera animates.
 *
 * <p>ponytail: Vanilla applies a later portal/nausea spin using private
 * animation state. If labels need to track those effects too, widen and mirror
 * that final projection mutation here; damage tilt and view bob are covered.
 */
public final class WorldScreenProjector {

    private GameRenderer renderer;
    private double cameraX;
    private double cameraY;
    private double cameraZ;
    private float forwardX;
    private float forwardY;
    private float forwardZ;
    private float fovDegrees = 70.0f;

    public void prepare(GameRenderer renderer, Camera camera) {
        this.renderer = renderer;
        Vec3 pos = camera.position();
        cameraX = pos.x;
        cameraY = pos.y;
        cameraZ = pos.z;
        forwardX = camera.forwardVector().x();
        forwardY = camera.forwardVector().y();
        forwardZ = camera.forwardVector().z();
        fovDegrees = renderer.getFov(camera, 0.0f, true);
    }

    public boolean project(double x, double y, double z,
                           int screenW, int screenH, double[] out) {
        if (renderer == null) return false;
        double rx = x - cameraX;
        double ry = y - cameraY;
        double rz = z - cameraZ;
        if (!isInFront(rx, ry, rz, forwardX, forwardY, forwardZ)) return false;

        Vec3 projected = renderer.projectPointToScreen(new Vec3(x, y, z));
        if (!Double.isFinite(projected.x) || !Double.isFinite(projected.y)) return false;

        out[0] = (projected.x * 0.5 + 0.5) * screenW;
        out[1] = (0.5 - projected.y * 0.5) * screenH;
        return true;
    }

    static Matrix4f composeViewProjection(Matrix4fc projection,
                                          Matrix4fc cameraEffects,
                                          Matrix4fc viewRotation,
                                          Matrix4f destination) {
        return destination.set(projection).mul(cameraEffects).mul(viewRotation);
    }

    static boolean isInFront(double x, double y, double z,
                             float forwardX, float forwardY, float forwardZ) {
        return x * forwardX + y * forwardY + z * forwardZ > 0.0;
    }

    public double depth(double x, double y, double z) {
        double rx = x - cameraX;
        double ry = y - cameraY;
        double rz = z - cameraZ;
        return rx * forwardX + ry * forwardY + rz * forwardZ;
    }

    public float fovDegrees() {
        return fovDegrees;
    }
}
