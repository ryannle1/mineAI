import asyncio
import base64
import logging
import time
from collections import defaultdict
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from app.config import Settings, get_settings
from app.memory import ConversationMemory
from app.providers import get_provider
from app.schemas import (
    Decision,
    Exchange,
    HealthResponse,
    ModelsResponse,
    Observation,
    OllamaHealth,
    SummarizeRequest,
    SummarizeResponse,
)
from app.providers.base import ProviderError, ProviderTimeout

log = logging.getLogger("companion.api")


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or get_settings()
    logging.basicConfig(level=settings.log_level.upper())

    provider = get_provider(settings)
    memory = ConversationMemory(settings.data_dir, settings.history_max_exchanges)
    locks: dict[str, asyncio.Lock] = defaultdict(asyncio.Lock)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        warmup_task = None
        if settings.provider == "ollama" and settings.warm_model_on_start:
            warmup_task = asyncio.create_task(provider.warmup())
        yield
        if warmup_task is not None:
            warmup_task.cancel()
        await provider.close()

    app = FastAPI(title="Companion Runtime", version="0.1.0", lifespan=lifespan)
    app.state.settings = settings
    app.state.provider = provider
    app.state.memory = memory

    # ------------------------------------------------------------------

    def error_body(request: Request, code: str, message: str) -> dict:
        return {
            "error": {
                "code": code,
                "message": message,
                "request_id": getattr(request.state, "request_id", None),
            }
        }

    @app.exception_handler(ProviderTimeout)
    async def timeout_handler(request: Request, exc: ProviderTimeout):
        return JSONResponse(status_code=504, content=error_body(request, exc.code, str(exc)))

    @app.exception_handler(ProviderError)
    async def provider_error_handler(request: Request, exc: ProviderError):
        return JSONResponse(status_code=502, content=error_body(request, exc.code, str(exc)))

    # ------------------------------------------------------------------

    @app.get("/health", response_model=HealthResponse)
    async def health() -> HealthResponse:
        provider_health = await provider.health()
        ollama_info = None
        if provider.name == "ollama":
            ollama_info = OllamaHealth(
                reachable=provider_health.model_available is not None,
                model_available=provider_health.model_available,
                version=provider_health.version,
            )
        return HealthResponse(
            status="ok" if provider_health.ok else "degraded",
            provider=provider.name,
            model=settings.model if provider.name == "ollama" else provider.name,
            detail=provider_health.detail,
            ollama=ollama_info,
        )

    @app.get("/models", response_model=ModelsResponse)
    async def models() -> ModelsResponse:
        return ModelsResponse(
            provider=provider.name,
            configured_model=settings.model if provider.name == "ollama" else provider.name,
            available=await provider.models(),
        )

    @app.post("/v1/decide", response_model=Decision)
    async def decide(obs: Observation, request: Request) -> Decision:
        request.state.request_id = obs.request_id
        started = time.perf_counter()
        if settings.debug_save_frames:
            save_debug_frames(settings, obs)
        async with locks[obs.agent.id]:
            history = memory.get(obs.agent.id)
            decision = await provider.decide(obs, history)
            memory.append(
                obs.agent.id,
                Exchange(
                    player=obs.player_prompt,
                    reply=decision.reply,
                    tool=decision.tool_calls[0].name if decision.tool_calls else None,
                    ts=time.time(),
                ),
            )
        log.info(
            "decide request_id=%s agent=%s tool=%s clarify=%s duration_ms=%d",
            obs.request_id,
            obs.agent.id,
            decision.tool_calls[0].name if decision.tool_calls else None,
            decision.needs_clarification,
            (time.perf_counter() - started) * 1000,
        )
        return decision

    @app.post("/v1/summarize-memory", response_model=SummarizeResponse)
    async def summarize_memory(body: SummarizeRequest, request: Request) -> SummarizeResponse:
        history = body.history if body.history is not None else memory.get(body.agent_id)
        summary = await provider.summarize(history, body.current_summary)
        return SummarizeResponse(summary=summary)

    return app


def save_debug_frames(settings: Settings, obs: Observation) -> None:
    """Only for developer debugging (spec section 9: frames are never saved otherwise)."""
    debug_dir = settings.data_dir / "debug_frames"
    try:
        debug_dir.mkdir(parents=True, exist_ok=True)
        for index, frame_b64 in enumerate(obs.frames):
            (debug_dir / f"{obs.request_id}_{index}.jpg").write_bytes(base64.b64decode(frame_b64))
    except Exception as error:
        log.warning("could not save debug frames: %s", error)


app = create_app()
