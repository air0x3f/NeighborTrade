"""Local V19 checks. Run from a checkout with the isolated demo already up."""
import argparse
import concurrent.futures
import json
import os
from pathlib import Path
import subprocess
import sys
import time
from urllib.request import build_opener, ProxyHandler, HTTPRedirectHandler

ROOT = Path(__file__).resolve().parents[2]
SERVICE = "neighbortrade-v19-backend-1"


class Direct(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def verify_local():
    port = int((ROOT / ".secrets/v19/port").read_text())
    address = subprocess.check_output(
        ["docker", "port", "neighbortrade-v19-frontend-1", "8080/tcp"],
        text=True, timeout=15).strip()
    if address != f"127.0.0.1:{port}":
        raise RuntimeError("Unexpected demo endpoint")
    return "http://" + address


def read(base, path):
    client = build_opener(ProxyHandler({}), Direct())
    with client.open(base + path, timeout=8) as response:
        payload = response.read()
    if path.startswith("/api/"):
        return json.loads(payload)["data"]
    if b'id="app"' not in payload:
        raise RuntimeError("Missing application mount")


def smoke(base):
    for route in ("/", "/recover", "/safety"):
        read(base, route)
    data = read(base, "/api/products?size=12")
    if len(data["content"]) != min(12, int(data["totalElements"])):
        raise RuntimeError("Public count mismatch")
    return [str(item["id"]) for item in data["content"]]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["smoke", "full", "concurrent", "performance", "recovery"])
    args = parser.parse_args()
    directory = ROOT / "work/v19" / str(time.time_ns())
    directory.mkdir(parents=True)
    print(directory, flush=True)
    base = verify_local()
    before = smoke(base)
    if args.mode == "concurrent":
        with concurrent.futures.ThreadPoolExecutor(max_workers=10) as pool:
            results = list(pool.map(lambda _: read(base, "/api/products?size=12"), range(10)))
        if not before or any([str(x["id"]) for x in page["content"]] != before for page in results):
            raise RuntimeError("Unexpected concurrent page")
    elif args.mode == "recovery":
        label = subprocess.check_output(["docker","inspect","-f",
            '{{index .Config.Labels "com.docker.compose.project"}}',SERVICE], text=True,timeout=15)
        if label.strip() != "neighbortrade-v19":
            raise RuntimeError("Unexpected project")
        subprocess.run(["docker","restart",SERVICE],timeout=90,check=True)
        for _ in range(45):
            time.sleep(2)
            try:
                if smoke(base) == before:
                    break
            except OSError:
                continue
        else:
            raise RuntimeError("No recovery within retry budget")
    elif args.mode == "performance":
        subprocess.run([sys.executable,"scripts/quality/probe.py"],cwd=ROOT,check=True,timeout=350)
    elif args.mode == "full":
        prefix = "jdbc:mysql://127.0.0.1:3308/neighbortrade_backend_test?"
        for key in ("TEST_DB_URL","TEST_FLYWAY_DB_URL"):
            if not os.getenv(key,"").startswith(prefix):
                raise RuntimeError("Isolated test JDBC settings required")
        if subprocess.check_output(["docker","port","nt-v19-verify","3306/tcp"],
                                    text=True,timeout=15).strip() != "127.0.0.1:3308":
            raise RuntimeError("Unexpected test instance")
        commands = [("backend",ROOT,["mvnw.cmd","-q","-f","backend/pom.xml","-Pcoverage","verify"]),
                    ("vitest",ROOT/"frontend",["npm.cmd","test","--","--maxWorkers=2"]),
                    ("build",ROOT/"frontend",["npm.cmd","run","build"])]
        commands[0][2][0] = str(ROOT/"mvnw.cmd")
        for name,cwd,cmd in commands:
            with (directory/(name+".log")).open("wb") as log:
                subprocess.run(cmd,cwd=cwd,stdout=log,stderr=subprocess.STDOUT,timeout=1500,check=True)
    (directory/"result.json").write_text(json.dumps({"mode":args.mode,"items":len(before),"ok":True}))


if __name__ == "__main__":
    main()
