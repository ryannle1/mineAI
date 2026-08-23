import json
from pathlib import Path

import pytest
from jsonschema import Draft202012Validator

from tests.helpers import make_observation

PROTOCOL_DIR = Path(__file__).resolve().parents[2] / "protocol"


@pytest.fixture(scope="module")
def decision_validator():
    return Draft202012Validator(json.loads((PROTOCOL_DIR / "decision.schema.json").read_text()))


async def test_health_ok_with_mock(client):
    response = await client.get("/health")
    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "ok"
    assert body["provider"] == "mock"
    assert body["ollama"] is None


async def test_models(client):
    response = await client.get("/models")
    assert response.status_code == 200
    assert response.json()["available"] == ["mock"]


async def test_decide_happy_path_matches_contract(client, decision_validator):
    response = await client.post("/v1/decide", json=make_observation())
    assert response.status_code == 200
    body = response.json()
    decision_validator.validate(body)
    assert body["tool_calls"][0]["name"] == "farm.maintain"
    assert body["tool_calls"][0]["arguments"]["field_id"] == "field_a"


async def test_decide_appends_memory(app, client):
    await client.post("/v1/decide", json=make_observation("harvest the wheat", request_id="req_1"))
    await client.post("/v1/decide", json=make_observation("now replant it", request_id="req_2"))
    history = app.state.memory.get("agent_01")
    assert len(history) == 2
    assert history[0].player == "harvest the wheat"
    assert history[1].tool == "farm.maintain"


async def test_decide_rejects_malformed_body(client):
    response = await client.post("/v1/decide", json={"request_id": "req_x"})
    assert response.status_code == 422


async def test_decide_rejects_bad_agent_id(client):
    obs = make_observation()
    obs["agent"]["id"] = "../evil"
    response = await client.post("/v1/decide", json=obs)
    assert response.status_code == 422


async def test_summarize_memory(client):
    await client.post("/v1/decide", json=make_observation("harvest the wheat"))
    response = await client.post("/v1/summarize-memory", json={"agent_id": "agent_01"})
    assert response.status_code == 200
    summary = response.json()["summary"]
    assert 0 < len(summary) <= 500


async def test_summarize_memory_with_explicit_history(client):
    response = await client.post(
        "/v1/summarize-memory",
        json={
            "agent_id": "agent_01",
            "history": [{"player": "harvest the field", "reply": "Done.", "tool": "farm.maintain", "ts": 0.0}],
            "current_summary": "Likes wheat.",
        },
    )
    assert response.status_code == 200
    assert response.json()["summary"]
