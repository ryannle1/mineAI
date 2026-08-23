package dev.companionai.skills;

import dev.companionai.agent.CompanionEntity;

import java.util.List;
import java.util.Map;

/**
 * Craft-gated tool allowlist (spec sections 5.2, 7): the set of tools shown to
 * the model AND accepted by the server validator, derived purely from what is
 * physically installed in the companion. No module -> no tools.
 */
public final class ToolRegistry {
	public static final String FARM_INSPECT = "farm.inspect";
	public static final String FARM_MAINTAIN = "farm.maintain";
	public static final String FARM_STOP = "farm.stop";

	public static final List<String> MAINTAIN_MODES =
			List.of("harvest_only", "replant_only", "harvest_and_replant");

	public record ToolDef(String name, List<String> targetTypes, Map<String, List<String>> arguments) {
	}

	public static List<ToolDef> toolsFor(CompanionEntity companion) {
		if (!companion.hasFarmingModule()) {
			return List.of();
		}
		return List.of(
				new ToolDef(FARM_INSPECT, List.of("field_anchor"), Map.of()),
				new ToolDef(FARM_MAINTAIN, List.of("field_anchor"), Map.of("mode", MAINTAIN_MODES)),
				new ToolDef(FARM_STOP, List.of(), Map.of())
		);
	}

	public static boolean isAllowed(CompanionEntity companion, String toolName) {
		return toolsFor(companion).stream().anyMatch(tool -> tool.name().equals(toolName));
	}

	private ToolRegistry() {
	}
}
