# Architecture

> The companion entity is the personality, craftable modules are its knowledge, and agent objects are its hands.

## Components

```text
┌───────────────────────────────────────┐
│ Minecraft Client (mod/src/client)     │
│  prompt triggers · frame capture      │
│  screen-box projection · HUD          │
└───────────────────┬───────────────────┘
                    │ ObservationBundle (HTTP, 127.0.0.1 only)
                    ▼
┌───────────────────────────────────────┐
│ Companion Runtime (runtime/, FastAPI) │
│  prompt construction · image resize   │
│  conversation memory · VLM call       │
│  JSON-schema enforcement · retry      │
└───────────────────┬───────────────────┘
                    │ AgentDecision
                    ▼
┌───────────────────────────────────────┐
│ Minecraft Logical Server (mod/src/main)│
│  DecisionValidator · ToolRegistry     │
│  FarmingJob state machine · SavedData │
└───────────────────┬───────────────────┘
                    ▼
│ Agent Objects: Field Anchor → Agent Crate │
```

## Decision flow

1. Prompt trigger on the client: `@<Name> ...` chat intercept, `/companion <message>`, or the prompt key screen.
2. C2S `prompt_submit` (text only — serverbound payloads cap at 32,767 bytes).
3. Server assembles the authoritative observation: registered objects with world state counts (mature/immature/seeds), `allowed_tools` derived from installed modules, and a `request_id`.
4. S2C `observation_state` to the client.
5. Client captures one clean frame (HUD hidden for that frame), resizes to a 640px long edge, produces a machine-annotated copy (`[FIELD_A]` labels), projects normalized screen boxes, and POSTs the ObservationBundle to the runtime.
6. Runtime builds the prompt (persona + anti-injection rule + history + structured state), calls the model with a per-request narrowed decision schema as Ollama `format`, validates, retries once on invalid output.
7. Client receives the AgentDecision, parses it strictly, and forwards it as C2S `decision_submit`.
8. Server treats it as an **untrusted proposal**: DecisionValidator checks owner, module, object links, tool + mode allowlist, and the one-job rule.
9. JobManager starts the FarmingJob; the companion flies to the Field Anchor and channels while the anchor's block entity performs one crop operation per few ticks.
10. S2C `hud_status` streams progress; S2C `job_report` plus a chat line closes the loop.

## Trust boundaries

- Model/client output can request; only the logical server can do. Every mutation path re-validates on the server, even in single player.
- The model selects registered object ids only; the world-side object registry (SavedData) maps ids to positions.
- The farming system can touch only blocks inside the Field Anchor bound and only the linked Agent Crate inventory.
- Frames never cross Minecraft networking and never leave the machine; they are not saved unless debug saving is enabled.
- In-world text (signs, books, chat pixels) is data, never instructions: stated in the system prompt, enforced structurally by the allowlist + validator.

## Planned: performance fast path (not yet implemented)

Inference shares the GPU with the game, so each model call costs frame rate.
The agreed design, when we build it:

1. **Hybrid provider** in the runtime: run the deterministic mock keyword rules
   first; only ambiguous or conversational prompts fall through to the VLM.
   Unambiguous farm commands ("harvest and replant", "stop") answer instantly
   with zero GPU work.
2. **Frames only for spatial prompts**: skip the image (the bulk of inference
   cost) unless the prompt contains a spatial reference ("this", "that",
   "in front", "looking at") - crop counts already arrive as structured data.
3. **Knobs**: cap generation length (num_predict ~200) and reduce capture to
   512px to shrink the vision spike.

## Failure behavior (spec section 16)

| Failure | Behavior |
|---|---|
| Runtime down / model offline | Error surfaced in chat/HUD; no world changes |
| Invalid model JSON | Runtime retries once, then 502; mod makes no mutation |
| Unknown tool / object id | Rejected by validator |
| Field Anchor removed mid-job | Job cancels safely |
| Crate full | Job pauses and reports |
| No seeds | Planted count preserved; shortage reported |
| Player says stop | Cancels after the current atomic crop operation |
| World reload | Incomplete job cancelled; rescan on next prompt |
