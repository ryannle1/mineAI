"""Pydantic mirrors of the protocol contracts (protocol/*.schema.json are the
contract of record; tests keep the two in sync).

Observation is inbound-lenient (unknown fields ignored so the mod may evolve
first); Decision is outbound-strict (extra fields forbidden so the mod's Java
validator can hard-reject anything unexpected).
"""

from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field

from app.config import Settings

ToolName = Literal["farm.inspect", "farm.maintain", "farm.stop"]
MaintainMode = Literal["harvest_only", "replant_only", "harvest_and_replant"]
ObjectType = Literal["field_anchor", "agent_crate", "companion"]

ALL_MAINTAIN_MODES: tuple[str, ...] = ("harvest_only", "replant_only", "harvest_and_replant")

OBJECT_ID_PATTERN = r"^[a-z][a-z0-9_]{0,63}$"


class AgentInfo(BaseModel):
    model_config = ConfigDict(extra="ignore")

    id: str = Field(pattern=OBJECT_ID_PATTERN)
    name: str = Field(min_length=1, max_length=32)
    personality: str = "friendly, practical, concise"
    installed_modules: list[str] = []
    memory_summary: str | None = None
    preferences: dict[str, Any] = {}


class WorldObject(BaseModel):
    model_config = ConfigDict(extra="ignore")

    id: str = Field(pattern=OBJECT_ID_PATTERN)
    type: ObjectType
    visible: bool = False
    screen_box: tuple[float, float, float, float] | None = None
    state: dict[str, Any] = {}


class AllowedTool(BaseModel):
    model_config = ConfigDict(extra="ignore")

    name: ToolName
    target_types: list[str] = []
    arguments: dict[str, list[str]] | None = None


class Observation(BaseModel):
    model_config = ConfigDict(extra="ignore")

    request_id: str = Field(min_length=1, max_length=64)
    player_prompt: str = Field(min_length=1, max_length=1000)
    frames: list[str] = Field(default=[], max_length=2)
    agent: AgentInfo
    objects: list[WorldObject] = []
    allowed_tools: list[AllowedTool] = []

    def field_ids(self) -> list[str]:
        return sorted(o.id for o in self.objects if o.type == "field_anchor")

    def crate_ids(self) -> list[str]:
        return sorted(o.id for o in self.objects if o.type == "agent_crate")

    def allowed_tool_names(self) -> list[str]:
        return sorted({t.name for t in self.allowed_tools})

    def allowed_modes(self) -> list[str]:
        for tool in self.allowed_tools:
            if tool.name == "farm.maintain" and tool.arguments and "mode" in tool.arguments:
                return list(tool.arguments["mode"])
        return list(ALL_MAINTAIN_MODES)


class ToolCall(BaseModel):
    model_config = ConfigDict(extra="forbid")

    name: ToolName
    arguments: dict[str, str] = {}


class Decision(BaseModel):
    model_config = ConfigDict(extra="forbid")

    reply: str = Field(min_length=1, max_length=300)
    needs_clarification: bool
    tool_calls: list[ToolCall] = Field(default=[], max_length=1)


class Exchange(BaseModel):
    """One prompt/reply pair kept in short-term conversation memory."""

    player: str
    reply: str
    tool: str | None = None
    ts: float


# ---------------------------------------------------------------------------
# API envelope models
# ---------------------------------------------------------------------------


class OllamaHealth(BaseModel):
    reachable: bool
    model_available: bool | None = None
    version: str | None = None


class HealthResponse(BaseModel):
    status: Literal["ok", "degraded"]
    provider: str
    model: str
    detail: str = ""
    ollama: OllamaHealth | None = None


class ModelsResponse(BaseModel):
    provider: str
    configured_model: str
    available: list[str]


class SummarizeRequest(BaseModel):
    model_config = ConfigDict(extra="ignore")

    agent_id: str = Field(pattern=OBJECT_ID_PATTERN)
    history: list[Exchange] | None = None
    current_summary: str | None = None


class SummarizeResponse(BaseModel):
    summary: str


# ---------------------------------------------------------------------------
# Dynamic decision schema + semantic cross-validation
# ---------------------------------------------------------------------------


class CrossValidationError(ValueError):
    """Model output was schema-valid but semantically wrong for this request."""


# Which argument keys each tool accepts / requires (spec sections 10-11).
TOOL_ARGUMENT_KEYS: dict[str, dict[str, set[str]]] = {
    "farm.inspect": {"required": {"field_id"}, "allowed": {"field_id"}},
    "farm.maintain": {"required": {"field_id", "mode"}, "allowed": {"field_id", "crate_id", "mode"}},
    "farm.stop": {"required": set(), "allowed": set()},
}


def build_decision_format(obs: Observation, settings: Settings) -> dict[str, Any]:
    """Build the per-request JSON schema sent to Ollama as ``format``.

    Enums are narrowed to what this request actually allows, and each tool is
    its own oneOf variant with its required arguments GRAMMATICALLY required -
    small models otherwise omit them. The model is structurally incapable of
    emitting unregistered object ids, disallowed tools, or incomplete calls.
    The schema must stay fully inlined: Ollama's schema-to-grammar converter
    mishandles $ref/$defs (ollama#8444).
    """
    tool_names = obs.allowed_tool_names()
    field_ids = obs.field_ids()
    crate_ids = obs.crate_ids()
    modes = obs.allowed_modes()

    def id_schema(ids: list[str]) -> dict[str, Any]:
        return {"type": "string", "enum": ids}

    variants: list[dict[str, Any]] = []
    for name in tool_names:
        required = sorted(TOOL_ARGUMENT_KEYS[name]["required"])
        allowed = TOOL_ARGUMENT_KEYS[name]["allowed"]
        properties: dict[str, Any] = {}
        if "field_id" in allowed and field_ids:
            properties["field_id"] = id_schema(field_ids)
        if "crate_id" in allowed and crate_ids:
            properties["crate_id"] = id_schema(crate_ids)
        if "mode" in allowed and modes:
            properties["mode"] = {"type": "string", "enum": modes}
        # A tool whose required argument has no registered target cannot be
        # offered at all (e.g. farm.inspect with zero fields registered).
        if any(key not in properties for key in required):
            continue
        variants.append({
            "type": "object",
            "additionalProperties": False,
            "required": ["name", "arguments"],
            "properties": {
                "name": {"const": name},
                "arguments": {
                    "type": "object",
                    "additionalProperties": False,
                    "required": required,
                    "properties": properties,
                },
            },
        })

    if not variants:
        tool_calls_schema: dict[str, Any] = {"type": "array", "maxItems": 0}
    else:
        tool_calls_schema = {
            "type": "array",
            "minItems": 0,
            "maxItems": 1,
            "items": {"oneOf": variants} if len(variants) > 1 else variants[0],
        }

    return {
        "type": "object",
        "additionalProperties": False,
        "required": ["reply", "needs_clarification", "tool_calls"],
        "properties": {
            "reply": {"type": "string", "minLength": 1, "maxLength": settings.max_reply_chars},
            "needs_clarification": {"type": "boolean"},
            "tool_calls": tool_calls_schema,
        },
    }


def cross_validate(decision: Decision, obs: Observation) -> None:
    """Reject decisions that are schema-valid but wrong for this observation.

    Grammar enforcement guarantees syntax only; this closes the semantic gaps
    (per-tool required arguments, ids registered in this request). The mod's
    server-side validator re-checks everything again regardless.
    """
    allowed_names = set(obs.allowed_tool_names())
    field_ids = set(obs.field_ids())
    crate_ids = set(obs.crate_ids())
    modes = set(obs.allowed_modes())

    for call in decision.tool_calls:
        if call.name not in allowed_names:
            raise CrossValidationError(f"tool '{call.name}' is not in allowed_tools")

        spec = TOOL_ARGUMENT_KEYS[call.name]
        keys = set(call.arguments)
        missing = spec["required"] - keys
        if missing:
            raise CrossValidationError(f"tool '{call.name}' missing required arguments: {sorted(missing)}")
        unexpected = keys - spec["allowed"]
        if unexpected:
            raise CrossValidationError(f"tool '{call.name}' got unexpected arguments: {sorted(unexpected)}")

        field_id = call.arguments.get("field_id")
        if field_id is not None and field_id not in field_ids:
            raise CrossValidationError(f"'{field_id}' is not a registered field_anchor id")
        crate_id = call.arguments.get("crate_id")
        if crate_id is not None and crate_id not in crate_ids:
            raise CrossValidationError(f"'{crate_id}' is not a registered agent_crate id")
        mode = call.arguments.get("mode")
        if mode is not None and mode not in modes:
            raise CrossValidationError(f"mode '{mode}' is not allowed for this request")
