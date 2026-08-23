import pytest
from httpx import ASGITransport, AsyncClient

from app.api import create_app
from app.config import Settings
from tests.helpers import make_observation


@pytest.fixture
def settings(tmp_path):
    return Settings(provider="mock", data_dir=tmp_path / "data", log_to_file=False, _env_file=None)


@pytest.fixture
def app(settings):
    return create_app(settings)


@pytest.fixture
async def client(app):
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as http_client:
        yield http_client


@pytest.fixture
def spec_observation():
    """The exact example from spec section 10 (frames replaced with a placeholder string)."""
    obs = make_observation(request_id="req_8421", frames=["cGxhY2Vob2xkZXI="])
    obs["allowed_tools"] = [
        {"name": "farm.inspect", "target_types": ["field_anchor"]},
        {
            "name": "farm.maintain",
            "target_types": ["field_anchor"],
            "arguments": {"mode": ["harvest_only", "replant_only", "harvest_and_replant"]},
        },
    ]
    return obs
