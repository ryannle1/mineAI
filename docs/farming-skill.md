# Farming Skill (V1)

One crop: wheat. One area shape: fixed 5×5 in front of the Field Anchor, oriented by its facing.

## Objects

- **Farming Module** — inserted into the Companion Core; unlocks exactly three tools: `farm.inspect`, `farm.maintain` (modes `harvest_only` / `replant_only` / `harvest_and_replant`), `farm.stop`. Grants no block-breaking permission by itself.
- **Field Anchor** — owner-bound block defining the 5×5 controlled area; the only farming target the model can select. Scans for mature wheat, immature wheat, empty farmland, invalid/blocked spaces.
- **Agent Crate** — owner-bound 27-slot inventory; the only inventory the farming system may touch. Seeds come out, harvest and surplus seeds go in.

## State machine

```text
IDLE → VALIDATE_JOB → MOVE_TO_FIELD_ANCHOR → SCAN_FIELD
     → RESERVE_SEEDS → HARVEST_NEXT_CROP → REPLANT_POSITION → TRANSFER_OUTPUT
     → (REPEAT per position) → REPORT_RESULT → IDLE
```

The job ticks inside the Field Anchor block entity (~one crop operation per 10 ticks) while the companion channels beside it. Outputs transfer to the crate after each operation, so an interrupted job never loses items.

## Invariants (enforced by the deterministic controller, tested by gametests)

1. Only mature wheat is harvested.
2. Only farmland inside the Field Anchor boundary is modified.
3. Only the linked Agent Crate is used.
4. One seed is reserved before harvesting a crop that must be replanted.
5. The agent never intentionally reduces the number of planted spaces.
6. Each block is revalidated immediately before modification.
7. Removing the Field Anchor or crate cancels the job safely.
8. Chunk unload pauses or cancels the job.
9. Only one active world-changing job per companion.
10. A cancellation prompt stops after the current atomic crop operation.
