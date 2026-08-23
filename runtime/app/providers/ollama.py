import asyncio
import json
import logging

import httpx
import ollama
from pydantic import ValidationError

from app.config import Settings
from app.images import normalize_frame
from app.prompts import build_messages, build_summarize_messages, retry_instruction
from app.providers.base import (
    AIProvider,
    InvalidModelOutput,
    ProviderError,
    ProviderHealth,
    ProviderTimeout,
)
from app.schemas import (
    CrossValidationError,
    Decision,
    Exchange,
    Observation,
    build_decision_format,
    cross_validate,
)

log = logging.getLogger("companion.ollama")

SUMMARY_FORMAT = {
    "type": "object",
    "additionalProperties": False,
    "required": ["summary"],
    "properties": {"summary": {"type": "string", "minLength": 1, "maxLength": 500}},
}


class OllamaProvider(AIProvider):
    name = "ollama"

    def __init__(self, settings: Settings):
        self._settings = settings
        self._client = ollama.AsyncClient(host=settings.ollama_url, timeout=settings.timeout_seconds)

    # ------------------------------------------------------------------

    async def decide(self, obs: Observation, history: list[Exchange]) -> Decision:
        settings = self._settings
        frames = [
            frame
            for frame in (normalize_frame(b64, settings.max_image_edge) for b64 in obs.frames)
            if frame is not None
        ]
        messages = build_messages(
            obs, history, frames, settings.max_reply_chars, settings.history_max_exchanges
        )
        decision_format = build_decision_format(obs, settings)

        last_error: Exception | None = None
        for attempt in range(1 + max(0, settings.retry_on_invalid)):
            response = await self._chat(messages, decision_format)
            content = getattr(getattr(response, "message", None), "content", None) or ""
            self._log_response(obs.request_id, response, attempt)
            try:
                decision = Decision.model_validate_json(content)
                cross_validate(decision, obs)
                return decision
            except (ValidationError, CrossValidationError) as error:
                last_error = error
                log.warning(
                    "invalid model output (attempt %d) for %s: %s; raw=%r",
                    attempt + 1,
                    obs.request_id,
                    error,
                    content[:200],
                )
                messages = [
                    *messages,
                    {"role": "assistant", "content": content},
                    {"role": "user", "content": retry_instruction(error)},
                ]
        raise InvalidModelOutput(str(last_error))

    async def _chat(self, messages: list[dict], response_format: dict):
        settings = self._settings
        try:
            return await self._client.chat(
                model=settings.model,
                messages=messages,
                format=response_format,
                options={"temperature": settings.temperature, "num_ctx": settings.num_ctx, "repeat_penalty": settings.repeat_penalty},
                keep_alive=settings.keep_alive,
                stream=False,
            )
        except (httpx.ConnectError, httpx.ConnectTimeout) as error:
            raise ProviderError(f"Ollama unreachable at {settings.ollama_url}: {error}") from error
        except (httpx.ReadTimeout, httpx.WriteTimeout, httpx.PoolTimeout, asyncio.TimeoutError) as error:
            raise ProviderTimeout(f"model timed out after {settings.timeout_seconds}s") from error
        except ollama.ResponseError as error:
            raise ProviderError(f"Ollama error: {error}") from error

    @staticmethod
    def _log_response(request_id: str, response, attempt: int) -> None:
        log.info(
            "ollama response request_id=%s attempt=%d prompt_tokens=%s output_tokens=%s duration_ms=%s",
            request_id,
            attempt + 1,
            getattr(response, "prompt_eval_count", None),
            getattr(response, "eval_count", None),
            (getattr(response, "total_duration", 0) or 0) // 1_000_000 or None,
        )

    # ------------------------------------------------------------------

    async def summarize(self, history: list[Exchange], current_summary: str | None) -> str:
        messages = build_summarize_messages(history, current_summary)
        try:
            response = await self._client.chat(
                model=self._settings.model,
                messages=messages,
                format=SUMMARY_FORMAT,
                options={"temperature": 0.1, "num_ctx": self._settings.num_ctx},
                keep_alive=self._settings.keep_alive,
                stream=False,
            )
        except (httpx.ConnectError, httpx.ConnectTimeout) as error:
            raise ProviderError(f"Ollama unreachable: {error}") from error
        except (httpx.ReadTimeout, httpx.WriteTimeout, asyncio.TimeoutError) as error:
            raise ProviderTimeout("summarize timed out") from error
        except ollama.ResponseError as error:
            raise ProviderError(f"Ollama error: {error}") from error
        content = getattr(getattr(response, "message", None), "content", None) or ""
        try:
            return str(json.loads(content)["summary"])[:500]
        except Exception as error:
            raise InvalidModelOutput(f"bad summary output: {error}") from error

    # ------------------------------------------------------------------

    async def health(self) -> ProviderHealth:
        try:
            listing = await self._client.list()
        except Exception as error:
            return ProviderHealth(
                ok=False,
                detail=f"Ollama unreachable at {self._settings.ollama_url}: {error}",
                model_available=None,
            )
        names = [m.model for m in getattr(listing, "models", []) if getattr(m, "model", None)]
        available = self._settings.model in names
        version = await self._fetch_version()
        detail = ""
        if not available:
            detail = (
                f"model '{self._settings.model}' not pulled "
                f"(run: ollama pull {self._settings.model}); available: {names or 'none'}. "
                "Note qwen3-vl requires Ollama >= 0.12.7."
            )
        return ProviderHealth(ok=available, detail=detail, model_available=available, version=version)

    async def _fetch_version(self) -> str | None:
        try:
            async with httpx.AsyncClient(timeout=3.0) as client:
                response = await client.get(f"{self._settings.ollama_url.rstrip('/')}/api/version")
                return response.json().get("version")
        except Exception:
            return None

    async def models(self) -> list[str]:
        try:
            listing = await self._client.list()
        except Exception:
            return []
        return [m.model for m in getattr(listing, "models", []) if getattr(m, "model", None)]

    async def warmup(self) -> None:
        try:
            await self._client.chat(
                model=self._settings.model,
                messages=[{"role": "user", "content": "Hi"}],
                options={"num_predict": 1},
                keep_alive=self._settings.keep_alive,
                stream=False,
            )
            log.info("model %s warmed up", self._settings.model)
        except Exception as error:
            log.info("warm-up skipped: %s", error)

    async def close(self) -> None:
        try:
            await self._client._client.aclose()
        except Exception:
            pass
