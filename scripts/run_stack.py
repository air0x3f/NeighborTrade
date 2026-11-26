"""Explicit local Compose startup. Never removes data volumes or prints credential values."""
import argparse,json,shutil,subprocess
from pathlib import Path
from prepare_secrets import prepare
from smoke_stack import smoke

def check_owner(root: Path, containers: list[dict]) -> None:
    for container in containers:
        labels = container.get("Config", {}).get("Labels", {})
        owner = labels.get("com.docker.compose.project.working_dir")
        if not owner or Path(owner).resolve() != root.resolve():
            raise SystemExit("Another checkout owns this Compose project. Use a separate "
                             "COMPOSE_PROJECT_NAME and FRONTEND_PORT. No services changed.")


def verify_checkout(docker: str, root: Path) -> None:
    ids = subprocess.check_output(
        [docker, "compose", "ps", "--all", "--quiet"], cwd=root, text=True
    ).split()
    if ids:
        metadata = subprocess.check_output(
            [docker, "inspect", *ids], cwd=root, text=True, encoding="utf-8"
        )
        check_owner(root, json.loads(metadata))


def prepare_for_start(docker: str, root: Path) -> None:
    config = json.loads(subprocess.check_output(
        [docker, "compose", "config", "--format", "json"], cwd=root, encoding="utf-8"
    ))
    volume = config["volumes"]["mysql_data"]["name"]
    volumes = subprocess.check_output(
        [docker, "volume", "ls", "--format", "{{.Name}}"], cwd=root, encoding="utf-8"
    ).splitlines()
    if volume in volumes:
        try:
            prepare(root, check=True)
        except (ValueError, OSError) as exc:
            raise SystemExit("Existing MySQL volume requires its original .secrets files. "
                             "Restore them or select an isolated COMPOSE_PROJECT_NAME.") from exc
    else:
        prepare(root)


def main():
    parser=argparse.ArgumentParser();parser.add_argument('action',choices=['up','stop','status']);args=parser.parse_args();root=Path(__file__).resolve().parents[1]
    docker=shutil.which('docker')
    if not docker:raise SystemExit('Docker is not installed or not on PATH. Install/start Docker Desktop (Linux containers), then rerun. No database was modified.')
    probe=subprocess.run([docker,'info','--format','{{.ServerVersion}}'],cwd=root,capture_output=True,text=True)
    if probe.returncode:raise SystemExit('Docker engine is unavailable. Start Docker Desktop in Linux-container mode, then rerun. No data was removed.')
    if args.action in ('up', 'stop'):
        verify_checkout(docker, root)
    if args.action=='up':
        prepare_for_start(docker, root)
        resolved=json.loads(subprocess.run([docker,'compose','config','--format','json'],cwd=root,check=True,capture_output=True,text=True).stdout)
        port=str(resolved['services']['frontend']['ports'][0]['published'])
        subprocess.run([docker,'compose','up','--build','-d'],cwd=root,check=True)
        smoke('http://127.0.0.1:'+port,300)
    elif args.action=='stop':subprocess.run([docker,'compose','stop'],cwd=root,check=True)
    else:subprocess.run([docker,'compose','ps'],cwd=root,check=True)
if __name__=='__main__':main()
