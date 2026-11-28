"""Replace local demo state only after a complete, durable write."""
import json
import os
from pathlib import Path
import tempfile


def write_state(path: Path, state: dict) -> None:
    if path.is_symlink() or path.parent.resolve() != path.parent.absolute():
        raise ValueError("Use a real local demo directory")
    with tempfile.NamedTemporaryFile(dir=path.parent, encoding="utf-8", mode="w",
                                     delete=False) as stream:
        temp = Path(stream.name)
        try:
            json.dump(state, stream, ensure_ascii=False, indent=2)
            stream.flush()
            os.fsync(stream.fileno())
            stream.close()
            os.replace(temp, path)
        finally:
            stream.close()
            temp.unlink(missing_ok=True)
