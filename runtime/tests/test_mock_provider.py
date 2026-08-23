import pytest

from app.providers.mock import MockProvider
from app.schemas import Observation
from tests.helpers import make_observation


@pytest.fixture
def provider(settings):
    return MockProvider(settings)


async def decide(provider, obs_dict):
    return await provider.decide(Observation.model_validate(obs_dict), history=[])


@pytest.mark.parametrize(
    ("prompt", "tool", "mode"),
    [
        ("Milo, harvest this wheat and replant it", "farm.maintain", "harvest_and_replant"),
        ("please maintain the field by the barn", "farm.maintain", "harvest_and_replant"),
        ("harvest the ripe wheat", "farm.maintain", "harvest_only"),
        ("replant the empty spots", "farm.maintain", "replant_only"),
        ("inspect the field", "farm.inspect", None),
        ("stop what you're doing", "farm.stop", None),
    ],
)
async def test_keyword_matrix(provider, prompt, tool, mode):
    decision = await decide(provider, make_observation(prompt))
    assert not decision.needs_clarification
    assert len(decision.tool_calls) == 1
    call = decision.tool_calls[0]
    assert call.name == tool
    if mode is not None:
        assert call.arguments["mode"] == mode
    if tool in ("farm.inspect", "farm.maintain"):
        assert call.arguments["field_id"] == "field_a"
    if tool == "farm.maintain":
        assert call.arguments["crate_id"] == "crate_a"


async def test_gibberish_asks_for_clarification(provider):
    decision = await decide(provider, make_observation("tell me about diamonds"))
    assert decision.needs_clarification
    assert decision.tool_calls == []


async def test_no_module_explains_and_makes_no_call(provider):
    decision = await decide(provider, make_observation("harvest the wheat", allowed_tools=[]))
    assert not decision.needs_clarification
    assert decision.tool_calls == []
    assert "Farming Module" in decision.reply


async def test_no_fields_registered_clarifies(provider):
    crate_only = [{"id": "crate_a", "type": "agent_crate", "visible": False, "state": {}}]
    decision = await decide(provider, make_observation("harvest the wheat", objects=crate_only))
    assert decision.needs_clarification
    assert decision.tool_calls == []


async def test_two_visible_fields_clarifies_naming_both(provider):
    objects = [
        {"id": "field_a", "type": "field_anchor", "visible": True, "state": {}},
        {"id": "field_b", "type": "field_anchor", "visible": True, "state": {}},
    ]
    decision = await decide(provider, make_observation("harvest the wheat", objects=objects))
    assert decision.needs_clarification
    assert decision.tool_calls == []
    assert "field a" in decision.reply and "field b" in decision.reply


async def test_explicit_field_mention_resolves(provider):
    objects = [
        {"id": "field_a", "type": "field_anchor", "visible": True, "state": {}},
        {"id": "field_b", "type": "field_anchor", "visible": True, "state": {}},
    ]
    decision = await decide(provider, make_observation("harvest field b", objects=objects))
    assert decision.tool_calls[0].arguments["field_id"] == "field_b"


async def test_named_location_preference_resolves(provider):
    objects = [
        {"id": "field_a", "type": "field_anchor", "visible": True, "state": {}},
        {"id": "field_b", "type": "field_anchor", "visible": True, "state": {}},
    ]
    decision = await decide(
        provider,
        make_observation(
            "harvest the home farm",
            objects=objects,
            preferences={"named_locations": {"home farm": "field_b"}},
        ),
    )
    assert decision.tool_calls[0].arguments["field_id"] == "field_b"


async def test_single_registered_but_invisible_field_resolves(provider):
    objects = [{"id": "field_a", "type": "field_anchor", "visible": False, "state": {}}]
    decision = await decide(provider, make_observation("harvest the wheat", objects=objects))
    assert decision.tool_calls[0].arguments["field_id"] == "field_a"


async def test_disallowed_mode_makes_no_call(provider):
    tools = [
        {
            "name": "farm.maintain",
            "target_types": ["field_anchor"],
            "arguments": {"mode": ["harvest_only"]},
        }
    ]
    decision = await decide(provider, make_observation("replant the field", allowed_tools=tools))
    assert decision.tool_calls == []


async def test_decisions_respect_decision_contract(provider):
    decision = await decide(provider, make_observation())
    assert 1 <= len(decision.reply) <= 300
    assert len(decision.tool_calls) <= 1
