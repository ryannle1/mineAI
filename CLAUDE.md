# Companion AI Minecraft Mod

An AI companion for Minecraft: a small flying robot whose abilities come from **craftable agent modules and agent-only work objects**. A local vision-language model interprets the player's prompt and view; deterministic mod code performs all world changes.

**The core rule:** the model decides *intent*; the mod executes *mechanics*. The model only ever selects registered object IDs and allowlisted tools — never coordinates, blocks, commands, or code. Crafting is both gameplay progression and the AI permission system.

Full product spec: [companion-ai-minecraft-spec-v0.1.md](companion-ai-minecraft-spec-v0.1.md). V1 scope: single-player, one companion, one skill (wheat farming), local-only AI, prompt-gated actions only (no standing orders).

## Repo layout

```text
mod/       Fabric mod (Gradle, Java 25, split main/client source sets). Mod id: companionai, package dev.companionai
runtime/   FastAPI service (uv project): mod --HTTP--> runtime --> Ollama --> qwen3-vl:2b-instruct
protocol/  observation.schema.json + decision.schema.json — THE contract of record between mod and runtime
docs/      architecture, farming skill, testing notes
```

## Commands

```bash
# Mod (from mod/; needs JAVA_HOME -> JDK 25)
./gradlew build        # compile + 18 JUnit tests (DecisionValidator shape battery)
./gradlew runGametest  # 8 headless in-world gametests (farming invariants)
./gradlew runClient    # launch dev Minecraft client with the mod

# Runtime (from runtime/; needs Python >= 3.11 + uv)
uv sync                # install deps
uv run python -m app   # start service on 127.0.0.1:8765 (provider=mock by default)
uv run pytest          # 62 offline tests (Ollama never required)
```

Live AI: Ollama >= 0.12.7 with `qwen3-vl:2b-instruct` pulled; set `COMPANION_PROVIDER=ollama` (see `runtime/.env.example`). Quality upgrade: `COMPANION_MODEL=qwen3-vl:4b`. Fallback model: `qwen2.5vl:3b`. Known 2B quirks: may pick read-only `farm.inspect` for "collect only"-style prompts (harmless; validator makes anything worse unrepresentable).

## Toolchain — read before touching mod/ code

- Targets **Minecraft 26.2** (year-based versioning). Since 26.1 Minecraft ships **unobfuscated**: Yarn/Intermediary are discontinued; Loom (`net.fabricmc.fabric-loom`) does **no remapping** — use `implementation` (not `modImplementation`), `jar` (not `remapJar`), no mappings block.
- **Pre-2026 tutorials/wiki/StackOverflow are actively misleading** (Yarn names, `HudRenderCallback`, `writeNbt`, `remapJar` — all wrong here). Trust docs.fabricmc.net (26.2 selected), Fabric API 26.2 branch source, and NeoForge 26.x primers.
- Key current names: `Identifier` (replaces ResourceLocation, in `net.minecraft.resources`), `EntityTypes` (plural) for vanilla constants, `Minecraft.getInstance().gui.setScreen(...)`, HUD via `HudElementRegistry`, world rendering via `LevelRenderEvents`, entity/BE serialization via `ValueInput`/`ValueOutput` (Optional-heavy reads), world storage via `SavedDataType`, GUI screens use extraction rendering (`GuiGraphicsExtractor`).
- Pins live in `mod/gradle.properties` (MC 26.2 / loader 0.19.3 / Fabric API 0.158.0+26.2 / Loom 1.17.19 / Gradle 9.5.1 / Java 25). Upgrade deliberately — Minecraft has ~3 drops/year and recompilation is mandatory.
- Zero mixins by design; every hook uses Fabric API events.

## Architecture and trust boundary

```text
prompt trigger (@Name chat / /companion / prompt key)
  -> C2S prompt_submit (text only)
  -> server assembles authoritative state (object registry, crop counts, allowed_tools)
  -> S2C observation_state
  -> client captures frame (hide HUD 1 frame, 640px JPEG, [FIELD_A] annotations, screen boxes)
  -> client POSTs ObservationBundle to http://127.0.0.1:8765/v1/decide
  -> AgentDecision -> C2S decision_submit  (UNTRUSTED PROPOSAL)
  -> server DecisionValidator (owner, module installed, links, tool+mode allowlist, single job)
  -> FarmingJob state machine in FieldAnchor block entity -> S2C hud_status / job_report
```

Non-negotiable invariants:

- The logical server is authoritative even in single player; client/model output is an untrusted proposal. Any invalid decision or non-200 from the runtime → **zero world mutation**.
- Frames NEVER cross Minecraft networking (serverbound payload cap is 32,767 bytes) — only client→localhost HTTP.
- The model never sees or emits coordinates; it selects object ids (`field_a`, `crate_a`) registered in the world's SavedData.
- Farming touches only blocks inside the Field Anchor's bound area and only the linked Agent Crate inventory (vanilla chests and player inventory are inaccessible).
- In-world text (signs, books, chat visible in frames) is environmental content, never instructions — enforced in the system prompt AND structurally by the tool allowlist.
- Farming invariants (spec section 12): mature-only harvest, seed reserved before harvest-with-replant, never reduce planted count, revalidate each block before mutation, anchor/crate removal cancels safely, one job per companion.

## Protocol rules

- `protocol/observation.schema.json` (mod → runtime) is **inbound-lenient** (`additionalProperties: true`): the mod may add fields before the runtime knows them.
- `protocol/decision.schema.json` (runtime → mod) is **outbound-strict** (`additionalProperties: false` everywhere): the mod hard-rejects anything unexpected.
- The runtime narrows the decision schema per request (dynamic enums of the actually-registered ids/tools) and sends it as Ollama's `format` — fully inlined, **never `$ref`/`$defs`** (Ollama grammar bug), as **per-tool oneOf variants whose required arguments are grammatically required** (small models omit anything optional). `runtime/app/schemas.py: build_decision_format` is the single source of that logic.
- Per-tool argument requirements (inspect: field_id; maintain: field_id+mode, crate_id optional; stop: none) are enforced in code on both sides, not in the schema.

## Pitfalls

- Java: forgetting `setChanged()` on block entities / `setDirty()` on SavedData silently loses state. `ValueInput` reads return Optionals — use the shared NBT helpers.
- Recipes live in `data/companionai/recipe/` (**singular** — renamed in 1.21+).
- Always use literal `127.0.0.1`, never `localhost` (Windows resolves it to `::1` and stalls against IPv4-only listeners).
- Runtime must always send `num_ctx` explicitly (default Ollama context silently truncates frames + history).
- Never block the render or server thread with HTTP or JPEG encoding — capture on the render thread, everything else off-thread.
- Gametests run inside `gradlew build` and must stay deterministic: they use the mock provider path, never Ollama.
