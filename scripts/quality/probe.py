import subprocess,time
from pathlib import Path

root=Path(__file__).resolve().parents[2]
name="neighbortrade-v19-backend-1"
def run(*args):
    return subprocess.check_output(args,cwd=root,timeout=300,text=True).strip()

if __name__=="__main__":
    if run("docker","inspect","-f",'{{index .Config.Labels "com.docker.compose.project"}}',name)!="neighbortrade-v19":
        raise RuntimeError("Wrong demo stack")
    out=root/"work"/"v19"/str(time.time_ns())
    out.mkdir(parents=True)
    run("javac","--release","17","-d",str(out),"scripts/quality/MarketProbe.java")
    print(out.name,flush=True)
    with (out/"market.csv").open("w") as csv:
        subprocess.run(["docker","run","--rm","--network","container:"+name,"--memory=256m",
                        "-v",str(out)+":/probe:ro","--entrypoint","java","neighbortrade-backend:v19",
                        "-XX:ActiveProcessorCount=2","-Xmx128m","-cp","/probe","MarketProbe"],
                       stdout=csv,timeout=300,check=True)
