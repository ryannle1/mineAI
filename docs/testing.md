# Testing

Everything below runs offline; Ollama is never required by any automated test.

## Runtime (Python)

```bash
cd runtime
uv run pytest
```

- `test_schemas.py` — spec §10/§11 examples round-trip through pydantic AND validate against `protocol/*.schema.json`; dynamic decision-format builder emits narrowed enums and never `$ref`; cross-validation rejects semantically wrong tool calls.
- `test_mock_provider.py` — keyword → tool/mode decision matrix, field resolution (explicit id > named location > single visible > single registered > clarification), module gating.
- `test_api.py` — endpoints via `httpx.ASGITransport`; memory growth; 422s on malformed input.
- `test_ollama_provider.py` — scripted fake `chat`: retry-on-invalid with corrective turn, semantic-retry, timeout → `ProviderTimeout`, dynamic `format` kwarg assertions, frame normalization.
- `test_images.py`, `test_memory.py` — resize/drop rules; ring buffer, persistence, path-traversal guard.

## Mod (Java)

```bash
cd mod
./gradlew build    # compiles, runs JUnit tests and Fabric gametests
./gradlew runClient
```

- JUnit (`fabric-loader-junit`) — pure-logic tests (validator decisions, field scanning classification).
- Fabric gametests — structure-templated 5×5 wheat farm exercising the farming invariants: harvest+replant counts, boundary containment, seed reservation, crate-full pause, anchor-removal cancellation.
- Manual pass — see the acceptance checklist in spec §20.

## End-to-end smoke (manual)

1. `cd runtime && uv run python -m app` (mock provider).
2. `cd mod && ./gradlew runClient`; create a world.
3. Craft Companion Core → spawn companion → install Farming Module → place Field Anchor beside a 5×5 wheat plot → place Agent Crate with seeds → link with the Core.
4. `@Milo harvest and replant the wheat` → job runs → report in chat; crops end up in the crate.
5. Stop the runtime and prompt again → clean error, zero world changes.
6. Repeat with `COMPANION_PROVIDER=ollama` for the live-model smoke.
