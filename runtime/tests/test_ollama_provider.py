import base64
import io
import json

import httpx
import pytest
from PIL import Image

from app.config import Settings
from app.providers.base import InvalidModelOutput, ProviderError, ProviderTimeout
from app.providers.ollama import OllamaProvider
from app.schemas import Observation
from tests.helpers import make_observation

VALID_CONTENT = json.dumps(
    {
        "reply": "I'll maintain the field.",
        "needs_clarification": False,
        "tool_calls": [
            {
                "name": "farm.maintain",
                "arguments": {"field_id": "field_a", "crate_id": "crate_a", "mode": "harvest_and_replant"},
            }
        ],
    }
)


class FakeMessage:
    def __init__(self, content: str):
        self.content = content


class FakeResponse:
    def __init__(self, content: str):
        self.message = FakeMessage(content)
        self.prompt_eval_count = 10
        self.eval_count = 5
        self.total_duration = 2_000_000


class FakeChat:
    """Stands in for ollama.AsyncClient.chat; feeds scripted outcomes in order."""

    def __init__(self, outcomes):
        self.outcomes = list(outcomes)
        self.calls: list[dict] = []

    async def __call__(self, **kwargs):
        self.calls.append(kwargs)
        outcome = self.outcomes.pop(0)
        if isinstance(outcome, Exception):
            raise outcome
        return FakeResponse(outcome)


@pytest.fixture
def provider(tmp_path):
    settings = Settings(provider="ollama", data_dir=tmp_path / "data", _env_file=None)
    return OllamaProvider(settings)


def observation(**kwargs) -> Observation:
    return Observation.model_validate(make_observation(**kwargs))


def tiny_jpeg_b64(size=(320, 240)) -> str:
    buffer = io.BytesIO()
    Image.new("RGB", size, (120, 180, 90)).save(buffer, "JPEG")
    return base64.b64encode(buffer.getvalue()).decode()


async def test_valid_first_try(provider, monkeypatch):
    fake = FakeChat([VALID_CONTENT])
    monkeypatch.setattr(provider._client, "chat", fake)
    decision = await provider.decide(observation(), history=[])
    assert decision.tool_calls[0].name == "farm.maintain"
    assert len(fake.calls) == 1


async def test_format_kwarg_has_dynamic_enums_and_no_refs(provider, monkeypatch):
    fake = FakeChat([VALID_CONTENT])
    monkeypatch.setattr(provider._client, "chat", fake)
    await provider.decide(observation(), history=[])
    fmt = fake.calls[0]["format"]
    text = json.dumps(fmt)
    assert "$ref" not in text and "$defs" not in text
    variants = fmt["properties"]["tool_calls"]["items"]["oneOf"]
    maintain = next(v for v in variants if v["properties"]["name"]["const"] == "farm.maintain")
    assert maintain["properties"]["arguments"]["properties"]["field_id"]["enum"] == ["field_a"]
    assert maintain["properties"]["arguments"]["required"] == ["field_id", "mode"]
    assert fake.calls[0]["stream"] is False
    assert fake.calls[0]["options"]["num_ctx"] == 8192


async def test_invalid_json_then_valid_retries_with_corrective_turn(provider, monkeypatch):
    fake = FakeChat(["this is not json", VALID_CONTENT])
    monkeypatch.setattr(provider._client, "chat", fake)
    decision = await provider.decide(observation(), history=[])
    assert decision.tool_calls[0].name == "farm.maintain"
    assert len(fake.calls) == 2
    retry_messages = fake.calls[1]["messages"]
    assert retry_messages[-2]["role"] == "assistant"
    assert retry_messages[-2]["content"] == "this is not json"
    assert retry_messages[-1]["role"] == "user"
    assert "invalid" in retry_messages[-1]["content"].lower()


async def test_semantically_wrong_output_triggers_retry(provider, monkeypatch):
    missing_mode = json.dumps(
        {
            "reply": "ok",
            "needs_clarification": False,
            "tool_calls": [{"name": "farm.maintain", "arguments": {"field_id": "field_a"}}],
        }
    )
    fake = FakeChat([missing_mode, VALID_CONTENT])
    monkeypatch.setattr(provider._client, "chat", fake)
    decision = await provider.decide(observation(), history=[])
    assert len(fake.calls) == 2
    assert decision.tool_calls[0].arguments["mode"] == "harvest_and_replant"


async def test_invalid_twice_raises(provider, monkeypatch):
    fake = FakeChat(["junk", "more junk"])
    monkeypatch.setattr(provider._client, "chat", fake)
    with pytest.raises(InvalidModelOutput):
        await provider.decide(observation(), history=[])
    assert len(fake.calls) == 2


async def test_read_timeout_maps_to_provider_timeout(provider, monkeypatch):
    fake = FakeChat([httpx.ReadTimeout("too slow")])
    monkeypatch.setattr(provider._client, "chat", fake)
    with pytest.raises(ProviderTimeout):
        await provider.decide(observation(), history=[])


async def test_connect_error_maps_to_provider_error(provider, monkeypatch):
    fake = FakeChat([httpx.ConnectError("refused")])
    monkeypatch.setattr(provider._client, "chat", fake)
    with pytest.raises(ProviderError):
        await provider.decide(observation(), history=[])


async def test_frames_are_normalized_and_passed_as_bytes(provider, monkeypatch):
    fake = FakeChat([VALID_CONTENT])
    monkeypatch.setattr(provider._client, "chat", fake)
    await provider.decide(observation(frames=[tiny_jpeg_b64()]), history=[])
    last_message = fake.calls[0]["messages"][-1]
    assert last_message["role"] == "user"
    assert isinstance(last_message["images"][0], bytes)


async def test_corrupt_frame_is_dropped_and_request_continues(provider, monkeypatch):
    fake = FakeChat([VALID_CONTENT])
    monkeypatch.setattr(provider._client, "chat", fake)
    bad = base64.b64encode(b"definitely not an image").decode()
    decision = await provider.decide(observation(frames=[bad]), history=[])
    assert decision.reply
    assert "images" not in fake.calls[0]["messages"][-1]


async def test_summarize_parses_summary(provider, monkeypatch):
    fake = FakeChat([json.dumps({"summary": "Player prefers the barn field."})])
    monkeypatch.setattr(provider._client, "chat", fake)
    summary = await provider.summarize([], "old summary")
    assert summary == "Player prefers the barn field."
