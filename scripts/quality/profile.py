"""Read-only V19 demo benchmarks, apart from demo login and one CSV ticket."""
import datetime
import json
import subprocess
import time
import uuid
from urllib.request import Request
from urllib.request import build_opener, ProxyHandler
from run import verify_local, Direct, ROOT, SERVICE

def main():
    base = verify_local()
    project = subprocess.check_output(["docker", "inspect", "-f",
        '{{index .Config.Labels "com.docker.compose.project"}}', SERVICE],
        text=True, timeout=15).strip()
    if project != "neighbortrade-v19":
        raise RuntimeError("Unexpected backend project")
    client = build_opener(ProxyHandler({}), Direct())
    accounts = json.loads((ROOT/".secrets/v19/demo-accounts.json").read_text("utf8"))

    def api(path, payload=None, token=None):
        headers = {"Content-Type":"application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        data = None if payload is None else json.dumps(payload).encode()
        with client.open(Request(base+"/api/"+path, data=data, headers=headers), timeout=12) as result:
            return json.load(result)["data"]

    def login(role):
        details = accounts[role]
        time.sleep(.65)
        return api("auth/login", {"identifier": details["username"],
                                  "password": details["password"]})["accessToken"]

    def probe(lines, report):
        with (out/report).open("w") as csv:
            subprocess.run(["docker","run","--rm","-i","--network","container:"+SERVICE,
                            "--memory=256m","-v",str(out)+":/probe:ro","--entrypoint","java",
                            "neighbortrade-backend:v19","-XX:ActiveProcessorCount=2","-Xmx128m",
                            "-cp","/probe","MarketProbe","--demo"],
                           input="".join("\t".join(row)+"\n" for row in lines).encode(),
                           stdout=csv,timeout=720,check=True)

    out = ROOT/"work/v19"/str(time.time_ns())
    out.mkdir(parents=True)
    print(out.name,flush=True)
    subprocess.run(["javac","--release","17","-d",str(out),"scripts/quality/MarketProbe.java"],
                   check=True,cwd=ROOT,timeout=60)
    peer = str(api("auth/me",token=login("seller2"))["id"])
    token = login("buyer3")
    endpoints = {
        "profile":"people/"+peer,
        "nearby":"spaces/nearby",
        "demands":"demands?tab=hall&sort=latest&page=0",
        "swap":"my/swaps",
        "offers":"negotiations?tab=all&sort=latest&page=0",
        "chat":"chat/peers/"+peer+"/messages",
        "notices":"my/notifications/unread-count",
        "assistant-status":"assistant/status",
    }
    probe([(name,path,token) for name,path in endpoints.items()], "reads.csv")
    admin = login("admin")
    today = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=8))).date()
    scope = dict(start=str(today-datetime.timedelta(days=6)), end=str(today), intent="ALL")
    ticket = api("ops/exports?format=csv&request="+str(uuid.uuid4()), scope, admin)
    query = "&".join(key+"="+value for key,value in scope.items())
    probe([("csv","ops/exports/"+ticket,admin),("board","ops/board?"+query,admin)], "ops.csv")

if __name__ == "__main__":
    main()
