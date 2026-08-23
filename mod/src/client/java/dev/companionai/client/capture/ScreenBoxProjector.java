package dev.companionai.client.capture;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.Optional;

/**
 * Projects world-space boxes into normalized screen boxes [x1, y1, x2, y2]
 * (origin top-left, 0..1) using the camera's combined view-rotation-projection
 * matrix. The model receives ONLY these normalized boxes plus object ids -
 * never world coordinates.
 */
public final class ScreenBoxProjector {
	private static final double MIN_VISIBLE_AREA = 1.0e-4;

	public static Optional<float[]> project(Matrix4f viewRotationProjection, Vec3 cameraPos, AABB box) {
		double[] xs = {box.minX, box.maxX};
		double[] ys = {box.minY, box.maxY};
		double[] zs = {box.minZ, box.maxZ};
		float minX = Float.MAX_VALUE;
		float minY = Float.MAX_VALUE;
		float maxX = -Float.MAX_VALUE;
		float maxY = -Float.MAX_VALUE;
		int inFront = 0;
		for (double x : xs) {
			for (double y : ys) {
				for (double z : zs) {
					Vector4f corner = new Vector4f(
							(float) (x - cameraPos.x),
							(float) (y - cameraPos.y),
							(float) (z - cameraPos.z),
							1.0f);
					viewRotationProjection.transform(corner);
					if (corner.w <= 0.01f) {
						continue;
					}
					inFront++;
					float screenX = (corner.x / corner.w + 1.0f) / 2.0f;
					float screenY = (1.0f - corner.y / corner.w) / 2.0f;
					minX = Math.min(minX, screenX);
					minY = Math.min(minY, screenY);
					maxX = Math.max(maxX, screenX);
					maxY = Math.max(maxY, screenY);
				}
			}
		}
		if (inFront == 0) {
			return Optional.empty();
		}
		float clampedMinX = clamp01(minX);
		float clampedMinY = clamp01(minY);
		float clampedMaxX = clamp01(maxX);
		float clampedMaxY = clamp01(maxY);
		double area = (double) (clampedMaxX - clampedMinX) * (clampedMaxY - clampedMinY);
		if (area < MIN_VISIBLE_AREA) {
			return Optional.empty();
		}
		return Optional.of(new float[]{clampedMinX, clampedMinY, clampedMaxX, clampedMaxY});
	}

	private static float clamp01(float value) {
		return Math.min(1.0f, Math.max(0.0f, value));
	}

	private ScreenBoxProjector() {
	}
}
