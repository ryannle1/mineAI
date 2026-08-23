package dev.companionai.client.capture;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.companionai.CompanionAiMod;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Completes the server's observation state into a full ObservationBundle:
 * one freshly captured machine-annotated frame plus per-object visibility and
 * normalized screen boxes. The server-internal "world_pos" hints are stripped
 * before anything is sent to the runtime - the model never sees coordinates.
 * If no frame can be captured (game paused, capture failure) the bundle goes
 * out text-only; the runtime treats frames as optional.
 */
public final class ObservationBundler {
	private static final long CAPTURE_TIMEOUT_SECONDS = 2;

	public static CompletableFuture<JsonObject> complete(Minecraft client, JsonObject observation) {
		List<FrameCapturer.ObjectRef> refs = collectRefs(observation);
		if (client.level == null || refs.isEmpty()) {
			stripWorldPositions(observation);
			return CompletableFuture.completedFuture(observation);
		}
		return FrameCapturer.requestCapture(refs)
				.orTimeout(CAPTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
				.handle((capture, error) -> {
					if (error != null) {
						CompanionAiMod.LOGGER.warn("Sending observation without frame: {}", error.toString());
					}
					apply(observation, capture);
					return observation;
				});
	}

	private static List<FrameCapturer.ObjectRef> collectRefs(JsonObject observation) {
		List<FrameCapturer.ObjectRef> refs = new ArrayList<>();
		if (!observation.has("objects")) {
			return refs;
		}
		for (var element : observation.getAsJsonArray("objects")) {
			JsonObject object = element.getAsJsonObject();
			if (!object.has("world_pos")) {
				continue;
			}
			JsonArray pos = object.getAsJsonArray("world_pos");
			refs.add(new FrameCapturer.ObjectRef(
					object.get("id").getAsString(),
					new BlockPos(pos.get(0).getAsInt(), pos.get(1).getAsInt(), pos.get(2).getAsInt()),
					"field_anchor".equals(object.get("type").getAsString())));
		}
		return refs;
	}

	private static void apply(JsonObject observation, FrameCapturer.CaptureResult capture) {
		if (observation.has("objects")) {
			for (var element : observation.getAsJsonArray("objects")) {
				JsonObject object = element.getAsJsonObject();
				object.remove("world_pos");
				String id = object.get("id").getAsString();
				float[] box = capture == null ? null : capture.screenBoxes().get(id);
				if (box != null) {
					object.addProperty("visible", true);
					JsonArray screenBox = new JsonArray();
					for (float value : box) {
						screenBox.add(Math.round(value * 1000.0f) / 1000.0f);
					}
					object.add("screen_box", screenBox);
				}
			}
		}
		if (capture != null && capture.annotatedJpeg().length > 0) {
			JsonArray frames = observation.getAsJsonArray("frames");
			frames.add(Base64.getEncoder().encodeToString(capture.annotatedJpeg()));
		}
	}

	private static void stripWorldPositions(JsonObject observation) {
		if (!observation.has("objects")) {
			return;
		}
		for (var element : observation.getAsJsonArray("objects")) {
			element.getAsJsonObject().remove("world_pos");
		}
	}

	private ObservationBundler() {
	}
}
