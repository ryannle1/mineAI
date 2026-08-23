import base64
import io

from PIL import Image

from app.images import MAX_BASE64_CHARS, normalize_frame


def jpeg_b64(size) -> tuple[str, bytes]:
    buffer = io.BytesIO()
    Image.new("RGB", size, (200, 120, 40)).save(buffer, "JPEG")
    raw = buffer.getvalue()
    return base64.b64encode(raw).decode(), raw


def test_large_frame_is_downscaled_to_max_edge():
    encoded, _ = jpeg_b64((1280, 720))
    result = normalize_frame(encoded, max_edge=640)
    assert result is not None
    image = Image.open(io.BytesIO(result))
    assert max(image.size) <= 640
    assert image.format == "JPEG"


def test_small_jpeg_passes_through_unmodified():
    encoded, raw = jpeg_b64((320, 240))
    assert normalize_frame(encoded, max_edge=640) == raw


def test_non_jpeg_is_reencoded():
    buffer = io.BytesIO()
    Image.new("RGB", (100, 100), (1, 2, 3)).save(buffer, "PNG")
    encoded = base64.b64encode(buffer.getvalue()).decode()
    result = normalize_frame(encoded, max_edge=640)
    assert result is not None
    assert Image.open(io.BytesIO(result)).format == "JPEG"


def test_corrupt_frame_is_dropped():
    encoded = base64.b64encode(b"not an image at all").decode()
    assert normalize_frame(encoded) is None


def test_invalid_base64_is_dropped():
    assert normalize_frame("!!!not-base64!!!") is None


def test_oversized_payload_is_dropped():
    assert normalize_frame("A" * (MAX_BASE64_CHARS + 1)) is None
