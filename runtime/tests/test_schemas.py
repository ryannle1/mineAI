import json
from pathlib import Path

import pytest
from jsonschema import Draft202012Validator
from pydantic import ValidationError

from app.config import Settings
from app.schemas import (
    CrossValidationError,
    Decision,
    Observation,
    build_decision_format,
    cross_validate,
)
from tests.helpers import make_observation

PROTOCOL_DIR = Path(__file__).resolve().parents[2] / "protocol"


@pytest.fixture(scope="module")
def observation_validator():
    return Draft202012Validator(json.loads((PROTOCOL_DIR / "observation.schema.json").read_text()))


@pytest.fixture(scope="module")
def decision_validator():
    return Draft202012Validator(json.loads((PROTOCOL_DIR / "decision.schema.json").read_text()))


SPEC_DECISION_ACTION = {
    "reply": "I'll harvest the mature wheat and replant the field.",
    "needs_clarification": False,
    "tool_calls": [
        {
            "name": "farm.maintain",
            "arguments": {"field_id": "field_a", "crate_id": "crate_a", "mode": "harvest_and_replant"},
        }
    ],
}

SPEC_DECISION_CLARIFY = {
    "reply": "Do you mean the wheat field by the barn or the one near the river?",
    "needs_clarification": True,
    "tool_calls": [],
}


def test_spec_observation_matches_protocol_schema(spec_observation, observation_validator):
    observation_validator.validate(spec_observation)
    parsed = Observation.model_validate(spec_observation)
    assert parsed.request_id == "req_8421"
    assert parsed.field_ids() == ["field_a"]
    assert parsed.crate_ids() == ["crate_a"]
    assert parsed.allowed_tool_names() == ["farm.inspect", "farm.maintain"]


def test_spec_decisions_match_protocol_schema(decision_validator):
    for example in (SPEC_DECISION_ACTION, SPEC_DECISION_CLARIFY):
        decision_validator.validate(example)
        parsed = Decision.model_validate(example)
        assert parsed.model_dump(exclude_none=True)["reply"] == example["reply"]


def test_decision_rejects_unknown_tool(decision_validator):
    bad = {
        "reply": "ok",
        "needs_clarification": False,
        "tool_calls": [{"name": "world.destroy", "arguments": {}}],
    }
    assert not decision_validator.is_valid(bad)
    with pytest.raises(ValidationError):
        Decision.model_validate(bad)


def test_decision_rejects_two_tool_calls(decision_validator):
    call = {"name": "farm.stop", "arguments": {}}
    bad = {"reply": "ok", "needs_clarification": False, "tool_calls": [call, call]}
    assert not decision_validator.is_valid(bad)
    with pytest.raises(ValidationError):
        Decision.model_validate(bad)


def test_decision_rejects_extra_fields(decision_validator):
    bad = {"reply": "ok", "needs_clarification": False, "tool_calls": [], "command": "/give"}
    assert not decision_validator.is_valid(bad)
    with pytest.raises(ValidationError):
        Decision.model_validate(bad)


def test_observation_rejects_bad_screen_box(observation_validator):
    obs = make_observation()
    obs["objects"][0]["screen_box"] = [0.1, 0.2, 0.3]
    assert not observation_validator.is_valid(obs)
    obs["objects"][0]["screen_box"] = [0.1, 0.2, 0.3, 1.5]
    assert not observation_validator.is_valid(obs)


def test_observation_is_inbound_lenient():
    obs = make_observation()
    obs["future_field"] = {"anything": True}
    obs["agent"]["mood"] = "sunny"
    parsed = Observation.model_validate(obs)
    assert parsed.agent.name == "Milo"


def test_build_decision_format_narrows_enums_and_requires_args():
    settings = Settings(provider="mock", _env_file=None)
    obs = Observation.model_validate(make_observation())
    fmt = build_decision_format(obs, settings)
    text = json.dumps(fmt)
    assert "$ref" not in text and "$defs" not in text
    assert fmt["properties"]["tool_calls"]["maxItems"] == 1
    variants = fmt["properties"]["tool_calls"]["items"]["oneOf"]
    by_name = {v["properties"]["name"]["const"]: v for v in variants}
    assert set(by_name) == {"farm.inspect", "farm.maintain", "farm.stop"}

    maintain_args = by_name["farm.maintain"]["properties"]["arguments"]
    assert maintain_args["required"] == ["field_id", "mode"]
    assert maintain_args["properties"]["field_id"]["enum"] == ["field_a"]
    assert maintain_args["properties"]["crate_id"]["enum"] == ["crate_a"]
    assert set(maintain_args["properties"]["mode"]["enum"]) == {
        "harvest_only", "replant_only", "harvest_and_replant"}

    inspect_args = by_name["farm.inspect"]["properties"]["arguments"]
    assert inspect_args["required"] == ["field_id"]

    stop_args = by_name["farm.stop"]["properties"]["arguments"]
    assert stop_args["required"] == [] and stop_args["properties"] == {}


def test_build_decision_format_drops_field_tools_without_fields():
    settings = Settings(provider="mock", _env_file=None)
    crate_only = [{"id": "crate_a", "type": "agent_crate", "visible": False, "state": {}}]
    obs = Observation.model_validate(make_observation(objects=crate_only))
    fmt = build_decision_format(obs, settings)
    items = fmt["properties"]["tool_calls"]["items"]
    # Only farm.stop can be offered: its variant is inlined without oneOf.
    assert items["properties"]["name"]["const"] == "farm.stop"


def test_build_decision_format_with_no_tools_forbids_calls():
    settings = Settings(provider="mock", _env_file=None)
    obs = Observation.model_validate(make_observation(allowed_tools=[]))
    fmt = build_decision_format(obs, settings)
    assert fmt["properties"]["tool_calls"] == {"type": "array", "maxItems": 0}


def test_cross_validate_accepts_spec_action():
    obs = Observation.model_validate(make_observation())
    cross_validate(Decision.model_validate(SPEC_DECISION_ACTION), obs)


@pytest.mark.parametrize(
    "call",
    [
        {"name": "farm.maintain", "arguments": {"field_id": "field_a"}},  # missing mode
        {"name": "farm.maintain", "arguments": {"field_id": "field_z", "mode": "harvest_only"}},  # bad id
        {"name": "farm.inspect", "arguments": {}},  # missing field_id
        {"name": "farm.stop", "arguments": {"field_id": "field_a"}},  # stop takes no args
        {"name": "farm.maintain", "arguments": {"field_id": "field_a", "mode": "harvest_only", "depth": "9"}},
    ],
)
def test_cross_validate_rejects_bad_calls(call):
    obs = Observation.model_validate(make_observation())
    decision = Decision.model_validate({"reply": "ok", "needs_clarification": False, "tool_calls": [call]})
    with pytest.raises(CrossValidationError):
        cross_validate(decision, obs)


def test_cross_validate_rejects_tool_not_allowed():
    obs = Observation.model_validate(
        make_observation(allowed_tools=[{"name": "farm.inspect", "target_types": ["field_anchor"]}])
    )
    decision = Decision.model_validate(SPEC_DECISION_ACTION)
    with pytest.raises(CrossValidationError):
        cross_validate(decision, obs)
