from functools import lru_cache
from pathlib import Path
from typing import Literal

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="COMPANION_", env_file=".env", extra="ignore")

    # Never bind beyond loopback: this service has no auth and proxies a local model.
    host: str = "127.0.0.1"
    port: int = 8765

    provider: Literal["mock", "ollama"] = "mock"

    ollama_url: str = "http://127.0.0.1:11434"
    model: str = "qwen3-vl:2b-instruct"
    temperature: float = 0.2
    # Ollama's server-side default context is small; frames + history overflow it
    # silently, so it must always be sent explicitly.
    num_ctx: int = 8192
    timeout_seconds: float = 60.0
    keep_alive: str = "10m"
    warm_model_on_start: bool = True

    retry_on_invalid: int = 1
    repeat_penalty: float = 1.1
    # Kept small: 2B models latch onto history and start echoing old replies.
    history_max_exchanges: int = 4
    max_image_edge: int = 640
    max_reply_chars: int = 300

    debug_save_frames: bool = False
    mock_delay_ms: int = 0
    data_dir: Path = Path("./data")
    log_level: str = "INFO"
    log_to_file: bool = True


@lru_cache
def get_settings() -> Settings:
    return Settings()
