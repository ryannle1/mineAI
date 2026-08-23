# Companion Runtime

Local AI runtime for the Companion AI Minecraft mod.

```text
Minecraft Fabric Mod  --HTTP-->  this FastAPI service  -->  Ollama  -->  qwen3-vl:2b-instruct
```

## Run

```bash
cd runtime
uv sync
uv run python -m app
```

The service binds `127.0.0.1:8765`. The default provider is `mock` (deterministic,
no model required). To use the real model:

1. Install Ollama >= 0.12.7 and `ollama pull qwen3-vl:2b-instruct`
2. `COMPANION_PROVIDER=ollama uv run python -m app` (or set it in `.env`)

## Endpoints

- `GET /health` — provider/model status (the mod polls this for "Local AI: Connected")
- `GET /models` — configured + available models
- `POST /v1/decide` — ObservationBundle in, AgentDecision out (see `../protocol/`)
- `POST /v1/summarize-memory` — compress conversation history into a short summary

## Tests

```bash
uv run pytest
```

Tests are fully offline; Ollama is never required.
