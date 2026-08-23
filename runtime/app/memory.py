"""Short-term per-agent conversation memory.

This is a cache, not the source of truth: the authoritative memory summary
lives in the Minecraft world save and rides in on every observation as
``agent.memory_summary``. Losing this store only degrades conversational
continuity until the next few exchanges.
"""

import json
import logging
import os
import re
from collections import deque
from pathlib import Path

from app.schemas import Exchange

log = logging.getLogger("companion.memory")

AGENT_ID_RE = re.compile(r"^[a-z0-9_-]{1,64}$")


class ConversationMemory:
    def __init__(self, data_dir: Path | None, max_exchanges: int = 6):
        self._dir = (data_dir / "history") if data_dir is not None else None
        self._max = max_exchanges
        self._store: dict[str, deque[Exchange]] = {}

    @staticmethod
    def _validate(agent_id: str) -> None:
        # Path-traversal guard: agent ids become filenames.
        if not AGENT_ID_RE.fullmatch(agent_id):
            raise ValueError(f"invalid agent id: {agent_id!r}")

    def _path(self, agent_id: str) -> Path:
        assert self._dir is not None
        return self._dir / f"{agent_id}.json"

    def _load(self, agent_id: str) -> deque[Exchange]:
        if agent_id in self._store:
            return self._store[agent_id]
        exchanges: deque[Exchange] = deque(maxlen=self._max)
        if self._dir is not None and self._path(agent_id).exists():
            try:
                raw = json.loads(self._path(agent_id).read_text(encoding="utf-8"))
                for item in raw[-self._max:]:
                    exchanges.append(Exchange.model_validate(item))
            except Exception as e:
                log.warning("could not load history for %s: %s", agent_id, e)
        self._store[agent_id] = exchanges
        return exchanges

    def _persist(self, agent_id: str) -> None:
        if self._dir is None:
            return
        self._dir.mkdir(parents=True, exist_ok=True)
        path = self._path(agent_id)
        tmp = path.with_suffix(".json.tmp")
        data = [e.model_dump() for e in self._store[agent_id]]
        tmp.write_text(json.dumps(data, indent=2), encoding="utf-8")
        os.replace(tmp, path)

    def get(self, agent_id: str) -> list[Exchange]:
        self._validate(agent_id)
        return list(self._load(agent_id))

    def append(self, agent_id: str, exchange: Exchange) -> None:
        self._validate(agent_id)
        self._load(agent_id).append(exchange)
        self._persist(agent_id)

    def clear(self, agent_id: str) -> None:
        self._validate(agent_id)
        self._store[agent_id] = deque(maxlen=self._max)
        if self._dir is not None and self._path(agent_id).exists():
            self._path(agent_id).unlink()
