package dev.companionai.client.capture;

import dev.companionai.CompanionAiMod;
import dev.companionai.objects.FieldAnchorBlockEntity;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;

import javax.imageio.ImageIO;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Captures one clean frame per prompt (spec section 9: no streaming, ever).
 * The capture runs at END_MAIN - after the level is rendered but before the
 * HUD is drawn - so chat and UI never appear in the frame. Pixel copy happens
 * on the render thread; scaling, annotation, and JPEG encoding are off-thread.
 */
public final class FrameCapturer {
	public static final int MAX_LONG_EDGE = 640;

	public record ObjectRef(String id, BlockPos pos, boolean fieldAnchor) {
	}

	public record CaptureResult(byte[] annotatedJpeg, Map<String, float[]> screenBoxes) {
	}

	private record PendingCapture(List<ObjectRef> objects, CompletableFuture<CaptureResult> future) {
	}

	private static volatile PendingCapture pending;

	public static void init() {
		LevelRenderEvents.END_MAIN.register(context -> onLevelRendered());
	}

	/** Resolves on a background thread once the next frame has been rendered. */
	public static CompletableFuture<CaptureResult> requestCapture(List<ObjectRef> objects) {
		PendingCapture request = new PendingCapture(objects, new CompletableFuture<>());
		pending = request;
		return request.future();
	}

	private static void onLevelRendered() {
		PendingCapture request = pending;
		if (request == null) {
			return;
		}
		pending = null;
		Minecraft minecraft = Minecraft.getInstance();
		try {
			Camera camera = minecraft.gameRenderer.mainCamera();
			Vec3 cameraPos = camera.position();
			Matrix4f viewRotationProjection = camera.getViewRotationProjectionMatrix(new Matrix4f());

			Map<String, float[]> boxes = new HashMap<>();
			for (ObjectRef ref : request.objects()) {
				ScreenBoxProjector.project(viewRotationProjection, cameraPos, boundsFor(minecraft, ref))
						.ifPresent(box -> boxes.put(ref.id(), box));
			}

			Screenshot.takeScreenshot(minecraft.gameRenderer.mainRenderTarget(), image -> {
				try {
					int width = image.getWidth();
					int height = image.getHeight();
					int[] abgr = image.getPixelsABGR();
					image.close();
					CompletableFuture.runAsync(() -> {
						try {
							byte[] jpeg = encodeAnnotated(abgr, width, height, boxes);
							request.future().complete(new CaptureResult(jpeg, boxes));
						} catch (Exception e) {
							request.future().completeExceptionally(e);
						}
					});
				} catch (Throwable t) {
					request.future().completeExceptionally(t);
				}
			});
		} catch (Throwable t) {
			CompanionAiMod.LOGGER.warn("Frame capture failed: {}", t.toString());
			request.future().completeExceptionally(t);
		}
	}

	/** Field anchors ground to their whole controlled area; everything else to its block. */
	private static AABB boundsFor(Minecraft minecraft, ObjectRef ref) {
		BlockPos pos = ref.pos();
		AABB block = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
		if (!ref.fieldAnchor() || minecraft.level == null
				|| !(minecraft.level.getBlockEntity(pos) instanceof FieldAnchorBlockEntity anchor)) {
			return block;
		}
		AABB bounds = block;
		for (BlockPos field : anchor.getControlledPositions()) {
			bounds = bounds.minmax(new AABB(field.getX(), field.getY(), field.getZ(),
					field.getX() + 1, field.getY() + 1, field.getZ() + 1));
		}
		return bounds;
	}

	// ------------------------------------------------------------------
	// Off-thread image work
	// ------------------------------------------------------------------

	private static byte[] encodeAnnotated(int[] abgr, int width, int height, Map<String, float[]> boxes)
			throws Exception {
		BufferedImage full = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		int[] rgb = new int[abgr.length];
		for (int i = 0; i < abgr.length; i++) {
			int pixel = abgr[i];
			rgb[i] = ((pixel & 0xFF) << 16) | (pixel & 0xFF00) | ((pixel >> 16) & 0xFF);
		}
		full.setRGB(0, 0, width, height, rgb, 0, width);

		double scale = Math.min(1.0, (double) MAX_LONG_EDGE / Math.max(width, height));
		int outWidth = Math.max(1, (int) Math.round(width * scale));
		int outHeight = Math.max(1, (int) Math.round(height * scale));
		BufferedImage out = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = out.createGraphics();
		graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		graphics.drawImage(full, 0, 0, outWidth, outHeight, null);

		// Machine-only annotations (spec section 9): [FIELD_A]-style labels the
		// player never sees, aligned with the normalized screen boxes.
		graphics.setStroke(new BasicStroke(2.0f));
		graphics.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
		for (Map.Entry<String, float[]> entry : boxes.entrySet()) {
			float[] box = entry.getValue();
			int x1 = Math.round(box[0] * outWidth);
			int y1 = Math.round(box[1] * outHeight);
			int x2 = Math.round(box[2] * outWidth);
			int y2 = Math.round(box[3] * outHeight);
			graphics.setColor(new Color(90, 255, 120));
			graphics.drawRect(x1, y1, Math.max(1, x2 - x1), Math.max(1, y2 - y1));
			String label = "[" + entry.getKey().toUpperCase(Locale.ROOT) + "]";
			int labelY = Math.max(12, y1 - 3);
			graphics.setColor(new Color(0, 0, 0, 160));
			graphics.fillRect(x1, labelY - 11, graphics.getFontMetrics().stringWidth(label) + 4, 13);
			graphics.setColor(new Color(90, 255, 120));
			graphics.drawString(label, x1 + 2, labelY);
		}
		graphics.dispose();

		ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
		ImageIO.write(out, "jpg", bytes);
		return bytes.toByteArray();
	}

	private FrameCapturer() {
	}
}
