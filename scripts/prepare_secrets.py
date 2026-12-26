"""Create local-only random Compose secrets; preserve all existing files and database volumes."""
import argparse,os,re,secrets
from pathlib import Path

NAMES={'mysql_root_password':32,'app_password':32,'migrator_password':32,'jwt_secret':48}
def secret_folder(root: Path):
    root=root.resolve()
    base=root/'.secrets'
    if base.resolve()!=base:raise ValueError('Refusing redirected secrets directory')
    prefix=os.environ.get("NT_SECRET_PREFIX","")
    variant=os.environ.get("COMPOSE_PROJECT_NAME")
    if prefix and (prefix not in ("v11c/","v12/","v13/","v13r1/","v14/","v15/","v16/","v17/","v18/","v19/",'v20/','v20-source/','v20-zip/','v20-restore/','v20-package/') or variant!="neighbortrade-"+prefix[:-1]):
        raise ValueError('Invalid local variant')
    if variant in ("neighbortrade-v11c","neighbortrade-v12","neighbortrade-v13","neighbortrade-v13r1","neighbortrade-v14","neighbortrade-v15","neighbortrade-v16","neighbortrade-v17","neighbortrade-v18","neighbortrade-v19",'neighbortrade-v20','neighbortrade-v20-source','neighbortrade-v20-zip','neighbortrade-v20-restore','neighbortrade-v20-package') and not prefix:
        raise ValueError('Use the matching local version launcher')
    folder=base/prefix
    if folder.resolve()!=folder:raise ValueError('Refusing redirected variant directory')
    return folder

def prepare(root:Path,check:bool=False):
    root=root.resolve()
    if not (root/'docker-compose.yml').is_file() or not (root/'backend/pom.xml').is_file():raise ValueError('Not a NeighborTrade deployment root')
    folder=secret_folder(root)
    missing=[]
    for name,size in NAMES.items():
        file=folder/name
        if file.is_symlink():raise ValueError('Secret files cannot be symbolic links')
        if file.exists():
            value=file.read_text(encoding='ascii').strip()
            if not re.fullmatch('[0-9a-f]{'+str(size*2)+'}',value):raise ValueError('Existing secret has invalid format: '+name+'; left it unchanged')
        else:missing.append(name)
    if check:
        if missing:raise ValueError('Missing local secrets: '+', '.join(missing))
        return []
    folder.mkdir(mode=0o700,parents=True,exist_ok=True)
    for name in missing:
        file=folder/name
        with file.open('x',encoding='ascii',newline='\n') as stream:stream.write(secrets.token_hex(NAMES[name]))
        # The private host directory prevents traversal; read-only files also support non-root Compose consumers.
        os.chmod(file,0o444)
    return missing
if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--root',type=Path,default=Path(__file__).resolve().parents[1]);parser.add_argument('--check',action='store_true');args=parser.parse_args()
    try:created=prepare(args.root,args.check)
    except (ValueError,OSError) as error:raise SystemExit(str(error))
    print('Secrets ready; '+str(len(created))+' files created. Values are never printed. Existing data and credentials were preserved.')
