from abc import ABC, abstractmethod
from typing import ClassVar

from pydantic import BaseModel

from app.schemas import Decision, Exchange, Observation


class ProviderHealth(BaseModel):
    ok: bool
    detail: str = ""
    model_available: bool | None = None
    version: str | None = None


class ProviderError(Exception):
    """Backend failure (unreachable, backend error). Maps to HTTP 502."""

    code = "provider_error"


class ProviderTimeout(ProviderError):
    """Model took too long. Maps to HTTP 504."""

    code = "model_timeout"


class InvalidModelOutput(ProviderError):
    """Output stayed invalid after the retry (spec section 16). Maps to HTTP 502."""

    code = "invalid_model_output"


class AIProvider(ABC):
    name: ClassVar[str]

    @abstractmethod
    async def decide(self, obs: Observation, history: list[Exchange]) -> Decision: ...

    @abstractmethod
    async def summarize(self, history: list[Exchange], current_summary: str | None) -> str: ...

    @abstractmethod
    async def health(self) -> ProviderHealth: ...

    async def models(self) -> list[str]:
        return []

    async def warmup(self) -> None:
        return None

    async def close(self) -> None:
        return None
