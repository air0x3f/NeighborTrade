"""Create explicitly labeled local demo accounts through real APIs; roles only in this Compose DB."""
from pathlib import Path
import argparse,json,os,secrets,shutil,subprocess,urllib.request,urllib.parse

def main():
    p=argparse.ArgumentParser();p.add_argument('--url',default='http://127.0.0.1:18000');a=p.parse_args();base=a.url.rstrip('/');u=urllib.parse.urlparse(base)
    if u.scheme!='http' or u.hostname!='127.0.0.1' or u.path or u.query or u.fragment or u.username:raise SystemExit('Only a loopback HTTP Compose URL is permitted.')
    root=Path(__file__).resolve().parent.parent;docker=shutil.which('docker')
    if not docker:raise SystemExit('Docker is unavailable; no accounts created.')
    def command(args,**kw):return subprocess.run([docker,'compose',*args],cwd=root,check=True,**kw)
    ids=command(['ps','--quiet','db'],capture_output=True,text=True).stdout.strip().splitlines()
    if len(ids)!=1:raise SystemExit('Exactly one running Compose db is required.')
    info=json.loads(subprocess.run([docker,'inspect',ids[0]],check=True,capture_output=True,text=True).stdout)[0]
    labels=info.get('Config',{}).get('Labels',{});working=labels.get('com.docker.compose.project.working_dir','')
    if os.path.normcase(str(Path(working).resolve()))!=os.path.normcase(str(root.resolve())):raise SystemExit('Compose database belongs to another checkout; left unchanged.')
    conf=json.loads(command(['config','--format','json'],capture_output=True,text=True).stdout)
    expected=int(conf['services']['frontend']['ports'][0]['published'])
    if u.port!=expected:raise SystemExit('URL port must match this checkout Compose frontend port.')
    directory=root/'.secrets'
    if not directory.is_dir() or directory.is_symlink():raise SystemExit('Run the normal stack setup first; secrets directory must be real.')
    file=directory/'demo-accounts.json'
    if file.is_symlink():raise SystemExit('Refusing a symlink credential file')
    data=json.loads(file.read_text(encoding='utf-8')) if file.exists() else {}
    def save():
        file.write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding='utf-8');file.chmod(0o600)
    def api(path,body,token=None):
        req=urllib.request.Request(base+path,data=json.dumps(body).encode(),headers={'Content-Type':'application/json',**({'Authorization':'Bearer '+token} if token else {})})
        with urllib.request.urlopen(req,timeout=20) as res:return json.load(res)['data']
    for role,name,label in [('buyer','demo_nt_buyer','买家'),('seller','demo_nt_seller','卖家'),('auditor','demo_nt_auditor','审核员'),('admin','demo_nt_admin','管理员'),('admin2','demo_nt_admin2','独立复核管理员')]:
        if role not in data:
            password='Demo_'+secrets.token_hex(16)+'!'
            created=api('/api/auth/register',{'username':name,'email':name+'@example.invalid','password':password,'displayName':'演示样例·'+label})
            data[role]={'username':name,'password':password,'id':str(created['id'])};save()
        uid=int(data[role]['id'])
        if uid<=1000 or data[role]['username']!=name:raise SystemExit('Unexpected saved demo account identity')
        if role in {'auditor','admin'}:
            rid=2 if role=='auditor' else 3
            sql=f"SELECT IF(DATABASE()='neighbortrade_dev',1,0); INSERT INTO user_roles(user_id,role_id,granted_by) SELECT id,{rid},NULL FROM users WHERE id={uid} AND username='{name}' AND NOT EXISTS(SELECT 1 FROM user_roles WHERE user_id={uid} AND role_id={rid});"
            command(['exec','-T','db','sh','-c','MYSQL_PWD="$(cat /run/secrets/mysql_root_password)" exec mysql -uroot --database=neighbortrade_dev --batch'],input=sql,text=True,capture_output=True)
        if role=='admin2':
            owner=api('/api/auth/login',{'identifier':data['admin']['username'],'password':data['admin']['password']})
            api('/api/admin/users/'+str(uid)+'/roles',{'role':'ADMIN'},owner['accessToken'])
        api('/api/auth/login',{'identifier':name,'password':data[role]['password']})
    print('Five local demo accounts are ready, including two independent administrators. Read .secrets/demo-accounts.json locally for their random passwords; do not commit or publish this file.')

if __name__=='__main__':main()
