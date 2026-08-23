"""Deterministic provider used for development and tests.

Lets the whole mod (Milestones A-C) be built and exercised with zero model
installed: simple keyword rules over the prompt, honest about the allowlist,
and it asks for clarification exactly where a careful model should.
"""

import asyncio

from app.config import Settings
from app.providers.base import AIProvider, ProviderHealth
from app.schemas import Decision, Exchange, Observation, ToolCall, WorldObject

STOP_WORDS = ("stop", "cancel", "halt", "never mind", "nevermind")
HARVEST_WORDS = ("harvest", "collect", "gather", "reap")
REPLANT_WORDS = ("replant", "reseed", "sow", "plant", "seed")
MAINTAIN_WORDS = ("maintain", "take care", "tend")
INSPECT_WORDS = ("inspect", "check", "status", "how many", "report")


def _contains_any(text: str, words: tuple[str, ...]) -> bool:
    return any(word in text for word in words)


def _pretty(object_id: str) -> str:
    return object_id.replace("_", " ")


class MockProvider(AIProvider):
    name = "mock"

    def __init__(self, settings: Settings):
        self._settings = settings

    async def decide(self, obs: Observation, history: list[Exchange]) -> Decision:
        if self._settings.mock_delay_ms > 0:
            await asyncio.sleep(self._settings.mock_delay_ms / 1000)

        prompt = obs.player_prompt.lower()
        allowed = set(obs.allowed_tool_names())

        if _contains_any(prompt, STOP_WORDS) and "farm.stop" in allowed:
            return Decision(
                reply="Stopping what I'm doing.",
                needs_clarification=False,
                tool_calls=[ToolCall(name="farm.stop", arguments={})],
            )

        if not allowed:
            return Decision(
                reply="I'd love to help, but I need a Farming Module installed in my core first.",
                needs_clarification=False,
                tool_calls=[],
            )

        wants_harvest = _contains_any(prompt, HARVEST_WORDS)
        wants_replant = _contains_any(prompt, REPLANT_WORDS)
        wants_maintain = _contains_any(prompt, MAINTAIN_WORDS)
        wants_inspect = _contains_any(prompt, INSPECT_WORDS)

        if (wants_harvest and wants_replant) or wants_maintain:
            return self._maintain(obs, "harvest_and_replant")
        if wants_harvest:
            return self._maintain(obs, "harvest_only")
        if wants_replant:
            return self._maintain(obs, "replant_only")
        if wants_inspect:
            return self._inspect(obs)

        return Decision(
            reply="Should I inspect the field, harvest, replant, or do both?",
            needs_clarification=True,
            tool_calls=[],
        )

    # ------------------------------------------------------------------

    def _resolve_field(self, obs: Observation) -> WorldObject | Decision:
        fields = [o for o in obs.objects if o.type == "field_anchor"]
        prompt = obs.player_prompt.lower()

        for field in fields:
            if field.id in prompt or _pretty(field.id) in prompt:
                return field

        named = obs.agent.preferences.get("named_locations") or {}
        if isinstance(named, dict):
            for location_name, object_id in named.items():
                if str(location_name).lower() in prompt:
                    for field in fields:
                        if field.id == object_id:
                            return field

        visible = [f for f in fields if f.visible]
        if len(visible) == 1:
            return visible[0]
        if not visible and len(fields) == 1:
            return fields[0]

        if not fields:
            return Decision(
                reply="I don't have any field to work with - place a Field Anchor at the edge of the farm first.",
                needs_clarification=True,
                tool_calls=[],
            )
        candidates = " or ".join(_pretty(f.id) for f in (visible or fields)[:3])
        return Decision(
            reply=f"Which field do you mean - {candidates}?",
            needs_clarification=True,
            tool_calls=[],
        )

    def _pick_crate(self, obs: Observation, field: WorldObject) -> str | None:
        crates = obs.crate_ids()
        linked = field.state.get("linked_crate")
        if isinstance(linked, str) and linked in crates:
            return linked
        return crates[0] if crates else None

    def _maintain(self, obs: Observation, mode: str) -> Decision:
        if "farm.maintain" not in obs.allowed_tool_names():
            return Decision(
                reply="I can't maintain fields with my current modules.",
                needs_clarification=False,
                tool_calls=[],
            )
        if mode not in obs.allowed_modes():
            return Decision(
                reply="I can't do that kind of field work right now.",
                needs_clarification=False,
                tool_calls=[],
            )
        field = self._resolve_field(obs)
        if isinstance(field, Decision):
            return field

        arguments = {"field_id": field.id, "mode": mode}
        crate = self._pick_crate(obs, field)
        if crate:
            arguments["crate_id"] = crate

        replies = {
            "harvest_and_replant": f"I'll maintain {_pretty(field.id)} - harvesting the ripe wheat and replanting.",
            "harvest_only": f"I'll harvest the mature wheat at {_pretty(field.id)}.",
            "replant_only": f"I'll replant the empty spots at {_pretty(field.id)}.",
        }
        return Decision(
            reply=replies[mode],
            needs_clarification=False,
            tool_calls=[ToolCall(name="farm.maintain", arguments=arguments)],
        )

    def _inspect(self, obs: Observation) -> Decision:
        if "farm.inspect" not in obs.allowed_tool_names():
            return Decision(
                reply="I can't inspect fields with my current modules.",
                needs_clarification=False,
                tool_calls=[],
            )
        field = self._resolve_field(obs)
        if isinstance(field, Decision):
            return field
        return Decision(
            reply=f"Let me take a look at {_pretty(field.id)}.",
            needs_clarification=False,
            tool_calls=[ToolCall(name="farm.inspect", arguments={"field_id": field.id})],
        )

    # ------------------------------------------------------------------

    async def summarize(self, history: list[Exchange], current_summary: str | None) -> str:
        if not history:
            return current_summary or "No conversation yet."
        recent = "; ".join(exchange.player for exchange in history[-3:])
        summary = f"Recent requests: {recent}"
        return summary[:500]

    async def health(self) -> ProviderHealth:
        return ProviderHealth(ok=True, detail="mock provider (no model)")

    async def models(self) -> list[str]:
        return ["mock"]
