"""Process-local counts only. Never store provider payloads or credentials."""
from threading import Lock

_lock = Lock()
_counts = {"copy": 0, "vision": 0, "image": 0}


def count_call(kind: str) -> None:
    with _lock:
        _counts[kind] += 1


def snapshot() -> dict[str, int]:
    with _lock:
        return _counts.copy()
