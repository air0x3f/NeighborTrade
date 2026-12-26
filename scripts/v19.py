"""Separate V19 demo stack, without modifying any other project or volume."""
import os,socket,subprocess,sys
from prepare_secrets import secret_folder
from pathlib import Path

root=Path(__file__).resolve().parents[1]
if len(sys.argv)!=2 or sys.argv[1] not in ('up','status','stop','demo','samples'):
    raise SystemExit("usage: python scripts/v19.py up|status|stop|demo|samples")
os.environ.update(COMPOSE_PROJECT_NAME="neighbortrade-v19",NT_SECRET_PREFIX="v19/",
                  NT_LOCAL_TAG="v19",COMPOSE_FILE=str(root/"docker-compose.yml"))
# Docker Desktop may have exhausted its default bridge pool. Only override
# IPAM when explicitly requested, and persist the choice for subsequent runs.
folder=secret_folder(root)
overlay=folder/"networks.yaml"
if overlay.is_symlink():raise SystemExit("Invalid network configuration")
if sys.argv[1]=="up" and os.environ.get("NT_V19_NETWORK") and not overlay.exists():
    import ipaddress
    block=ipaddress.ip_network(os.environ["NT_V19_NETWORK"])
    if block.version!=4 or block.prefixlen!=27 or not block.is_private:raise SystemExit("Use an available private IPv4 /27")
    web,data=block.subnets()
    folder.mkdir(parents=True,exist_ok=True)
    overlay.write_text("networks: {web: {ipam: {config: [{subnet: "+str(web)+"}]}}, data: {internal: true, ipam: {config: [{subnet: "+str(data)+"}]}}}\n")
if overlay.exists():os.environ["COMPOSE_FILE"]+=os.pathsep+str(overlay)
os.environ["COMPOSE_FILE"]+=os.pathsep+str(root/"deploy/v18-local.yaml")
location=folder/"port"
if location.is_symlink():raise SystemExit("Redirected port file")
port=int(location.read_text()) if location.exists() else 18020
if not 1024<=port<=65535:raise SystemExit('Invalid saved port')
if sys.argv[1]=='up':
    bound=subprocess.run(['docker','port','neighbortrade-v19-frontend-1'],capture_output=True,text=True)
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
if sys.argv[1]=="samples":
    from seed_demo_products import main
    main(benchmark=True)
elif sys.argv[1]=="demo":
    import json
    accounts = folder / "demo-accounts.json"
    products = folder / "demo-products.json"
    if accounts.is_symlink() or products.is_symlink():
        raise SystemExit("Refusing redirected demo state")
    if not products.exists():
        run("create_demo_accounts.py")
    elif not accounts.exists():
        raise SystemExit("Restore the matching demo accounts before resuming")
    state = json.loads(products.read_text(encoding="utf-8")) if products.exists() else {}
    if any(not state.get(str(i), {}).get("listed" if i < 5 else "submitted") for i in range(1, 6)):
        run("seed_demo_products.py")
    else:
        print("Demo state complete. No accounts or products changed.")
else:
    run("run_stack.py",sys.argv[1])
