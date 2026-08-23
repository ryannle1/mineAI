from app.config import Settings
from app.providers.base import AIProvider


def get_provider(settings: Settings) -> AIProvider:
    if settings.provider == "ollama":
        from app.providers.ollama import OllamaProvider

        return OllamaProvider(settings)
    from app.providers.mock import MockProvider

    return MockProvider(settings)
