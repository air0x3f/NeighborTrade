"""Separate V13 demo stack, without modifying any other project or volume."""
import os,subprocess,sys
from pathlib import Path

root=Path(__file__).resolve().parents[1]
if len(sys.argv)!=2 or sys.argv[1] not in ('up','status','stop','demo'):
    raise SystemExit("usage: python scripts/v13.py up|status|stop|demo")
os.environ.update(COMPOSE_PROJECT_NAME="neighbortrade-v13",FRONTEND_PORT="18014",
                  NT_SECRET_PREFIX="v13/",NT_LOCAL_TAG="v13",COMPOSE_FILE=str(root/"docker-compose.yml"))
def run(script,*args):
    subprocess.run([sys.executable,str(root/"scripts"/script),*args],check=True,cwd=root)
if sys.argv[1]=="demo":
    if not (root/".secrets/v13/demo-products.json").exists(): run("create_demo_accounts.py")
    if not (root/".secrets/v13/demo-products.json").exists(): run("seed_demo_products.py")
else:
    run("run_stack.py",sys.argv[1])
