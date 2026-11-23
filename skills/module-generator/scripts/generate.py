import argparse,json,re
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('--root',type=Path,required=True);p.add_argument('--module',choices=['user','product','reservation','review','notification','admin'],required=True);p.add_argument('--feature',required=True);p.add_argument('--role',choices=['USER','AUDITOR','ADMIN'],required=True);p.add_argument('--route',required=True);p.add_argument('--output',type=Path,required=True);a=p.parse_args();r=a.root.resolve()
if not (r/'backend/pom.xml').is_file():raise SystemExit('Missing project')
if not re.fullmatch(r'[A-Z][A-Za-z0-9]{2,50}',a.feature):raise SystemExit('Invalid Java feature name')
if not re.fullmatch(r'/api/[a-z0-9/{}-]+',a.route):raise SystemExit('Invalid route')
out=(r/a.output).resolve();allowed=(r/'work').resolve()
if not out.is_relative_to(allowed):raise SystemExit('Generate only under the project work directory')
template=Path(__file__).resolve().parent.parent/'templates';files=[]
names=['Controller','Service','Repository','Response']
for name in names:
    if (out/(a.feature+name+'.java')).exists():raise SystemExit('Refusing to overwrite '+a.feature+name+'.java')
out.mkdir(parents=True,exist_ok=True)
for name in names:
    content=(template/(name+'.java.tpl')).read_text(encoding='utf-8')
    for key,value in {'MODULE':a.module,'FEATURE':a.feature,'ROLE':a.role,'ROUTE':a.route}.items():content=content.replace('__'+key+'__',value)
    target=out/(a.feature+name+'.java')
    if target.exists():raise SystemExit('Refusing to overwrite '+target.name)
    target.write_text(content,encoding='utf-8');files.append(str(target.relative_to(r)))
print(json.dumps({'stagedOnly':True,'files':files,'next':'Implement and review before integration; generated code is not counted as a working feature.'},ensure_ascii=False))
