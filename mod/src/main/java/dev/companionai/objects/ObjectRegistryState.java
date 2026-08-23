package dev.companionai.objects;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.companionai.CompanionAiMod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * World-authoritative registry of agent objects. Object ids ("field_a",
 * "crate_a") are the ONLY handles the AI model ever sees or selects; this
 * registry maps them back to real positions. Pinned to the overworld save.
 */
public class ObjectRegistryState extends SavedData {
	public static final String FIELD_PREFIX = "field";
	public static final String CRATE_PREFIX = "crate";

	public record ObjectRecord(String type, Identifier dimension, BlockPos pos, UUID owner, Optional<String> linkedTo) {
		public static final Codec<ObjectRecord> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.STRING.fieldOf("type").forGetter(ObjectRecord::type),
				Identifier.CODEC.fieldOf("dimension").forGetter(ObjectRecord::dimension),
				BlockPos.CODEC.fieldOf("pos").forGetter(ObjectRecord::pos),
				UUIDUtil.CODEC.fieldOf("owner").forGetter(ObjectRecord::owner),
				Codec.STRING.optionalFieldOf("linked_to").forGetter(ObjectRecord::linkedTo)
		).apply(instance, ObjectRecord::new));

		public ObjectRecord withLink(Optional<String> link) {
			return new ObjectRecord(type, dimension, pos, owner, link);
		}
	}

	private static final Codec<ObjectRegistryState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.unboundedMap(Codec.STRING, ObjectRecord.CODEC).fieldOf("objects").forGetter(state -> state.objects),
			Codec.unboundedMap(Codec.STRING, Codec.INT).fieldOf("counters").forGetter(state -> state.counters)
	).apply(instance, ObjectRegistryState::new));

	public static final SavedDataType<ObjectRegistryState> TYPE = new SavedDataType<>(
			CompanionAiMod.id("object_registry"), ObjectRegistryState::new, CODEC, null);

	private final Map<String, ObjectRecord> objects;
	private final Map<String, Integer> counters;

	public ObjectRegistryState() {
		this.objects = new HashMap<>();
		this.counters = new HashMap<>();
	}

	private ObjectRegistryState(Map<String, ObjectRecord> objects, Map<String, Integer> counters) {
		this.objects = new HashMap<>(objects);
		this.counters = new HashMap<>(counters);
	}

	public static ObjectRegistryState get(MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(TYPE);
	}

	// ------------------------------------------------------------------

	public String register(String prefix, Identifier dimension, BlockPos pos, UUID owner) {
		String id = allocateId(prefix);
		objects.put(id, new ObjectRecord(prefix, dimension, pos.immutable(), owner, Optional.empty()));
		setDirty();
		return id;
	}

	public void unregister(String id) {
		ObjectRecord removed = objects.remove(id);
		if (removed == null) {
			return;
		}
		// Clear dangling links pointing at the removed object.
		objects.replaceAll((otherId, record) ->
				record.linkedTo().filter(id::equals).isPresent() ? record.withLink(Optional.empty()) : record);
		setDirty();
	}

	public void link(String fieldId, String crateId) {
		ObjectRecord field = objects.get(fieldId);
		ObjectRecord crate = objects.get(crateId);
		if (field == null || crate == null) {
			return;
		}
		objects.put(fieldId, field.withLink(Optional.of(crateId)));
		objects.put(crateId, crate.withLink(Optional.of(fieldId)));
		setDirty();
	}

	public Optional<ObjectRecord> byId(String id) {
		return Optional.ofNullable(objects.get(id));
	}

	public Optional<String> findIdAt(Identifier dimension, BlockPos pos) {
		for (Map.Entry<String, ObjectRecord> entry : objects.entrySet()) {
			if (entry.getValue().dimension().equals(dimension) && entry.getValue().pos().equals(pos)) {
				return Optional.of(entry.getKey());
			}
		}
		return Optional.empty();
	}

	public Map<String, ObjectRecord> all() {
		return Map.copyOf(objects);
	}

	private String allocateId(String prefix) {
		String id;
		do {
			int count = counters.merge(prefix, 1, Integer::sum) - 1;
			id = prefix + "_" + (count < 26 ? String.valueOf((char) ('a' + count)) : String.valueOf(count));
		} while (objects.containsKey(id));
		return id;
	}

	/** "field_a" -> "Field A" for chat messages. */
	public static String pretty(String id) {
		StringBuilder out = new StringBuilder();
		for (String part : id.split("_")) {
			if (!part.isEmpty()) {
				out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1)).append(' ');
			}
		}
		return out.toString().trim();
	}
}
