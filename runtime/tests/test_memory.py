import pytest

from app.memory import ConversationMemory
from app.schemas import Exchange


def exchange(index: int) -> Exchange:
    return Exchange(player=f"prompt {index}", reply=f"reply {index}", tool=None, ts=float(index))


def test_ring_truncates_at_max(tmp_path):
    memory = ConversationMemory(tmp_path, max_exchanges=6)
    for index in range(8):
        memory.append("agent_01", exchange(index))
    history = memory.get("agent_01")
    assert len(history) == 6
    assert history[0].player == "prompt 2"
    assert history[-1].player == "prompt 7"


def test_persistence_survives_new_instance(tmp_path):
    first = ConversationMemory(tmp_path, max_exchanges=6)
    first.append("agent_01", exchange(1))
    first.append("agent_01", exchange(2))

    second = ConversationMemory(tmp_path, max_exchanges=6)
    history = second.get("agent_01")
    assert [e.player for e in history] == ["prompt 1", "prompt 2"]


def test_no_data_dir_is_memory_only():
    memory = ConversationMemory(None, max_exchanges=6)
    memory.append("agent_01", exchange(1))
    assert len(memory.get("agent_01")) == 1


def test_path_traversal_agent_id_rejected(tmp_path):
    memory = ConversationMemory(tmp_path, max_exchanges=6)
    with pytest.raises(ValueError):
        memory.append("../evil", exchange(1))
    with pytest.raises(ValueError):
        memory.get("agent/../../x")


def test_clear_removes_history_and_file(tmp_path):
    memory = ConversationMemory(tmp_path, max_exchanges=6)
    memory.append("agent_01", exchange(1))
    memory.clear("agent_01")
    assert memory.get("agent_01") == []
    assert ConversationMemory(tmp_path, max_exchanges=6).get("agent_01") == []


def test_corrupt_history_file_is_tolerated(tmp_path):
    memory = ConversationMemory(tmp_path, max_exchanges=6)
    memory.append("agent_01", exchange(1))
    (tmp_path / "history" / "agent_01.json").write_text("{corrupt", encoding="utf-8")
    fresh = ConversationMemory(tmp_path, max_exchanges=6)
    assert fresh.get("agent_01") == []
