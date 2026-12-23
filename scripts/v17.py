"""Separate V17 demo stack, without modifying any other project or volume."""
import os,socket,subprocess,sys
from prepare_secrets import secret_folder
from pathlib import Path

root=Path(__file__).resolve().parents[1]
if len(sys.argv)!=2 or sys.argv[1] not in ('up','status','stop','demo'):
    raise SystemExit("usage: python scripts/v17.py up|status|stop|demo")
os.environ.update(COMPOSE_PROJECT_NAME="neighbortrade-v17",NT_SECRET_PREFIX="v17/",
                  NT_LOCAL_TAG="v17",COMPOSE_FILE=str(root/"docker-compose.yml"))
# Docker Desktop may have exhausted its default bridge pool. Only override
# IPAM when explicitly requested, and persist the choice for subsequent runs.
folder=secret_folder(root)
overlay=folder/"networks.yaml"
if overlay.is_symlink():raise SystemExit("Invalid network configuration")
if sys.argv[1]=="up" and os.environ.get("NT_V17_NETWORK") and not overlay.exists():
    import ipaddress
    block=ipaddress.ip_network(os.environ["NT_V17_NETWORK"])
    if block.version!=4 or block.prefixlen!=27 or not block.is_private:raise SystemExit("Use an available private IPv4 /27")
    web,data=block.subnets()
    folder.mkdir(parents=True,exist_ok=True)
    overlay.write_text("networks: {web: {ipam: {config: [{subnet: "+str(web)+"}]}}, data: {internal: true, ipam: {config: [{subnet: "+str(data)+"}]}}}\n")
if overlay.exists():os.environ["COMPOSE_FILE"]+=os.pathsep+str(overlay)
location=folder/"port"
if location.is_symlink():raise SystemExit("Redirected port file")
port=int(location.read_text()) if location.exists() else 18018
if not 1024<=port<=65535:raise SystemExit('Invalid saved port')
if sys.argv[1]=='up':
    bound=subprocess.run(['docker','port','neighbortrade-v17-frontend-1'],capture_output=True,text=True)
    if not any(line.endswith(':'+str(port)) for line in bound.stdout.splitlines()):
        with socket.socket() as probe:
            try: probe.bind(('127.0.0.1',port))
            except OSError: probe.bind(('127.0.0.1',0))
            port=probe.getsockname()[1]
    location.parent.mkdir(exist_ok=True,parents=True)
    location.write_text(str(port))
print(f'http://127.0.0.1:{port}',flush=True)
os.environ["FRONTEND_PORT"]=str(port)
def run(script,*args):
    subprocess.run([sys.executable,str(root/"scripts"/script),*args],check=True,cwd=root)
if sys.argv[1]=="demo":
    if not (root/".secrets/v17/demo-products.json").exists(): run("create_demo_accounts.py")
    if not (root/".secrets/v17/demo-products.json").exists(): run("seed_demo_products.py")
else:
    run("run_stack.py",sys.argv[1])
