"""Read-only HTTP acceptance checks for the real Nginx/API boundary."""
import argparse
import json
import re
import time
import urllib.error
import urllib.request


def smoke(base: str, wait: int):
    match = re.fullmatch(r"http://(?:127\.0\.0\.1|localhost):([0-9]{1,5})", base)
    if not match or not 1 <= int(match[1]) <= 65535:
        raise ValueError("Use a local deployment URL for this smoke check")
    deadline = time.monotonic() + wait
    while True:
        try:
            with urllib.request.urlopen(base + "/api/categories/tree", timeout=5) as response:
                categories = json.load(response)
            if (isinstance(categories, dict) and categories.get("code") == "OK"
                    and isinstance(categories.get("data"), list) and categories["data"]):
                break
        except (OSError, ValueError):
            pass
        if time.monotonic() >= deadline:
            raise RuntimeError("Backend/API did not become ready within the check window")
        time.sleep(1)
    for path in ("/trades/123", "/trade-coordination", "/assistant"):
        with urllib.request.urlopen(base + path, timeout=5) as response:
            if response.status != 200 or b'id="app"' not in response.read():
                raise RuntimeError("Missing SPA fallback for " + path)
    for path in ("/api/my/products", "/api/my/waitlist", "/api/assistant/status"):
        try:
            with urllib.request.urlopen(base + path, timeout=5):
                raise RuntimeError("Protected endpoint unexpectedly public: " + path)
        except urllib.error.HTTPError as error:
            error.close()
            if error.code != 401:
                raise RuntimeError("Expected authentication for " + path) from error
    print("PASS: category query, three SPA routes and three authentication checks.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", default="http://127.0.0.1:18000")
    parser.add_argument("--wait", type=int, default=120)
    args = parser.parse_args()
    smoke(args.url.rstrip("/"), max(1, min(args.wait, 300)))
