"""Resolve the frontend in this checkout, including FRONTEND_PORT overrides."""
import json
import time
import urllib.error
import urllib.request
from pathlib import Path
import subprocess

from run_stack import verify_checkout


def open_with_retry(request, timeout=30, attempts=5):
    """前端 Nginx 对 /api/auth/* 限流 2r/s（突发 5）；演示脚本连跑时按 429 退避重试。"""
    for attempt in range(attempts):
        try:
            return urllib.request.urlopen(request, timeout=timeout)
        except urllib.error.HTTPError as error:
            if error.code != 429 or attempt == attempts - 1:
                raise
            error.close()
            time.sleep(1.0 * (attempt + 1))


def frontend_url(config: dict, requested: str | None = None) -> str:
    ports = config["services"]["frontend"]["ports"]
    if len(ports) != 1 or ports[0].get("host_ip") != "127.0.0.1":
        raise SystemExit("Demo requires one loopback-only frontend port.")
    port = int(ports[0]["published"])
    if not 1 <= port <= 65535:
        raise SystemExit("Invalid frontend port.")
    url = f"http://127.0.0.1:{port}"
    if requested is not None and requested.rstrip("/") != url:
        raise SystemExit("Demo URL must match the Compose frontend.")
    return url


def demo_url(root: Path, requested: str | None = None) -> str:
    verify_checkout("docker", root)
    config = json.loads(subprocess.check_output(
        ["docker", "compose", "config", "--format", "json"], cwd=root, encoding="utf-8"
    ))
    url = frontend_url(config, requested)
    bound = subprocess.check_output(
        ["docker", "compose", "port", "frontend", "8080"], cwd=root, encoding="utf-8"
    ).strip()
    if "http://" + bound != url:
        raise SystemExit("Running frontend port differs from configuration.")
    return url
