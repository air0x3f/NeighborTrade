"""Separate V13-R1 demo stack, without modifying any other project or volume."""
import os,subprocess,sys
from pathlib import Path

root=Path(__file__).resolve().parents[1]
if len(sys.argv)!=2 or sys.argv[1] not in ('up','status','stop','demo'):
    raise SystemExit("usage: python scripts/v13r1.py up|status|stop|demo")
import socket
location=root/'.secrets/v13r1/port'
port=int(location.read_text()) if location.exists() else 18024
if sys.argv[1]=='up':
    bound=subprocess.run(['docker','port','neighbortrade-v13r1-frontend-1'],capture_output=True,text=True)
    if not any(line.endswith(':'+str(port)) for line in bound.stdout.splitlines()):
        with socket.socket() as probe:
            try: probe.bind(('127.0.0.1',port))
            except OSError: probe.bind(('127.0.0.1',0))
            port=probe.getsockname()[1]
    location.parent.mkdir(exist_ok=True,parents=True)
    location.write_text(str(port))
print(f'http://127.0.0.1:{port}',flush=True)
os.environ.update(COMPOSE_PROJECT_NAME="neighbortrade-v13r1",FRONTEND_PORT=str(port),
                  NT_SECRET_PREFIX="v13r1/",NT_LOCAL_TAG="v13r1",COMPOSE_FILE=str(root/"docker-compose.yml"))
def run(script,*args):
    subprocess.run([sys.executable,str(root/"scripts"/script),*args],check=True,cwd=root)
if sys.argv[1]=="demo":
    if not (root/".secrets/v13r1/demo-products.json").exists(): run("create_demo_accounts.py")
    if not (root/".secrets/v13r1/demo-products.json").exists(): run("seed_demo_products.py")
else:
    run("run_stack.py",sys.argv[1])
