"""Defensive frame normalization.

The mod already resizes captures to a 640px long edge, but the runtime clamps
again (spec section 14 assigns image resizing here). A frame that cannot be
decoded is dropped rather than failing the request - the model can still work
from text and ask for clarification.
"""

import base64
import io
import logging

from PIL import Image

log = logging.getLogger("companion.images")

# ~8 MB of decoded image data; anything bigger is rejected before decoding.
MAX_BASE64_CHARS = 11_000_000


def normalize_frame(frame_b64: str, max_edge: int = 640) -> bytes | None:
    """Return JPEG bytes at most ``max_edge`` on the long side, or None to drop."""
    if len(frame_b64) > MAX_BASE64_CHARS:
        log.warning("dropping frame: base64 payload too large (%d chars)", len(frame_b64))
        return None
    try:
        raw = base64.b64decode(frame_b64)
        image = Image.open(io.BytesIO(raw))
        image.load()
    except Exception as e:
        log.warning("dropping frame: cannot decode image: %s", e)
        return None

    if max(image.size) <= max_edge and image.format == "JPEG":
        return raw

    image = image.convert("RGB")
    width, height = image.size
    longest = max(width, height)
    if longest > max_edge:
        scale = max_edge / longest
        image = image.resize(
            (max(1, round(width * scale)), max(1, round(height * scale))),
            Image.Resampling.LANCZOS,
        )
    out = io.BytesIO()
    image.save(out, "JPEG", quality=85)
    return out.getvalue()
