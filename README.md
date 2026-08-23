# Companion AI — a craftable AI companion for Minecraft

A Fabric mod where a small flying robot companion interprets what you *say* using a **local vision-language model**, while deterministic mod code does all the actual work. The model decides intent; the mod executes mechanics. Crafting is the permission system:

```text
Farming Module + Field Anchor + Agent Crate + "Harvest and replant this wheat field"
    = one validated, server-authoritative farming job
```

Everything runs on your machine — no internet, no accounts, no data leaves your PC.

Spec: [companion-ai-minecraft-spec-v0.1.md](companion-ai-minecraft-spec-v0.1.md) · Architecture: [docs/architecture.md](docs/architecture.md)

## Requirements

| What | Version | Why |
|---|---|---|
| Java (JDK) | 25 (Temurin) | build + run the mod (Minecraft 26.2) |
| Python | ≥ 3.11 + [uv](https://docs.astral.sh/uv/) | the AI runtime service |
| Ollama | ≥ 0.12.7 | serves the local vision model (optional until you want live AI) |
| Model | `qwen3-vl:2b-instruct` (~1.9 GB) | `ollama pull qwen3-vl:2b-instruct` |

## Quick start

1. **Start the AI runtime** (terminal 1):

```bash
cd runtime
uv sync
uv run python -m app
```

   By default it uses the **mock provider** — deterministic keyword rules, no model needed, great for trying the mod. For the real model, make sure Ollama is running with the model pulled, then start with `COMPANION_PROVIDER=ollama` (or copy `runtime/.env.example` to `runtime/.env` and edit).

2. **Start Minecraft** (terminal 2):

```bash
cd mod
./gradlew runClient
```

   (On Windows: `gradlew.bat runClient`.) Create a singleplayer world with cheats if you want the test commands.

3. **In game:**
   1. Craft a **Companion Core** (copper + amethyst + ender pearl + redstone) and use it in the air — your companion spawns and binds to you.
   2. Craft and place a **Field Anchor** at the edge of a wheat field, *facing the field* (it controls the 5×5 area in front of it — hold the Core to see the boundary).
   3. Craft and place an **Agent Crate**, put wheat seeds in it.
   4. Link them: use the Core on the Field Anchor, then on the Agent Crate.
   5. Craft a **Farming Module** and use it on your companion to install it.
   6. Talk to it: type **`@Milo harvest and replant the wheat`** in chat, or `/companion <message>`, or press **G** for the prompt screen.

   The companion flies to the anchor, channels, and works the field crop by crop — harvest goes into the crate, one seed is reserved before each replant, and it reports when done. Say `@Milo stop` to cancel. Use the Core on the companion... or just use it in air to open the companion screen (name, personality, AI status, cancel).

## Model quality notes

`qwen3-vl:2b-instruct` is small. The structured-output grammar guarantees it can only ever emit registered object ids and allowlisted tools — and the server re-validates everything — but it sometimes picks `farm.inspect` when you wanted a harvest-only pass, or chats a little oddly. If you have ~4 GB to spare, the one-line upgrade is:

```bash
ollama pull qwen3-vl:4b
```

then set `COMPANION_MODEL=qwen3-vl:4b` in `runtime/.env`. Fallback vision model: `qwen2.5vl:3b`.

## Tests

```bash
cd runtime && uv run pytest        # 62 offline tests (no Ollama needed)
cd mod && ./gradlew build          # compile + 18 JUnit invalid-decision tests
cd mod && ./gradlew runGametest    # 8 headless in-world farming-invariant tests
```

## Security model (short version)

- The model only ever selects **registered object ids** and **craft-gated tools**; per-request JSON grammar makes anything else unrepresentable, and the logical server re-validates every decision anyway. Invalid output = zero world mutation.
- The farming system can only touch blocks inside a Field Anchor's bound area and only the linked Agent Crate — never vanilla chests or player inventories.
- Text on signs/books/chat visible in a frame is environmental content, never instructions.
- Frames are captured only when you prompt, resized to 640px, sent only to `127.0.0.1`, and never saved (unless you enable debug saving).

## Repo layout

```text
mod/       Fabric mod (Java 25, Minecraft 26.2)
runtime/   FastAPI service: mod → HTTP → Ollama → qwen3-vl
protocol/  observation/decision JSON Schemas — the wire contract
docs/      architecture, farming skill, testing
```
