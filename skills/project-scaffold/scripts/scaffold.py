"""Initialize small repository conventions without overwriting existing business files."""
import argparse,hashlib,json
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('--root',type=Path,required=True);p.add_argument('--check',action='store_true');a=p.parse_args();r=a.root.resolve()
for name in ['backend/pom.xml','frontend/package.json','database/migration']:
    if not (r/name).exists():raise SystemExit('Not a NeighborTrade project: missing '+name)
assets = Path(__file__).resolve().parent.parent / 'assets'
expected = json.loads((assets / 'migration-baseline.json').read_text(encoding='utf-8'))
migrations={}
for folder in ['database/migration','backend/src/main/resources/db/migration']:
    actual = {path.name: hashlib.sha256(path.read_bytes()).hexdigest().upper()
              for path in sorted((r / folder).glob('*.sql'))}
    missing = expected.keys() - actual.keys()
    extra = actual.keys() - expected.keys()
    drifted = {name for name in expected.keys() & actual.keys() if expected[name] != actual[name]}
    if missing or extra or drifted:
        raise SystemExit(f'Frozen migration check failed in {folder}: '
                         f'missing={sorted(missing)}, unexpected={sorted(extra)}, drifted={sorted(drifted)}')
    migrations[folder] = actual
changed=[];editor=r/'.editorconfig';template=assets/'editorconfig'
if not editor.exists() and not a.check:editor.write_text(template.read_text(),encoding='utf-8');changed.append('.editorconfig')
ignore=r/'.gitignore';text=ignore.read_text(encoding='utf-8') if ignore.exists() else ''
needed=['/.secrets/','!**/.env.example'];missing=[line for line in needed if line not in text.splitlines()]
if missing and not a.check:
    with ignore.open('a',encoding='utf-8') as out:out.write('\n# Local deployment secrets; keep configuration examples\n'+'\n'.join(missing)+'\n')
    changed.append('.gitignore');missing=[]
result={'migrations':migrations,'node':json.loads((r/'frontend/package.json').read_text())['engines'],'changed':changed,'missingIgnoreRules':missing,'checkOnly':a.check}
if not a.check:
    output=r/'docs/architecture/generated/project-baseline.json';output.parent.mkdir(parents=True,exist_ok=True);output.write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps({'frozenFiles':sum(len(files) for files in migrations.values()),'changed':changed,'missingIgnoreRules':missing,'checkOnly':a.check},ensure_ascii=False))
if missing:raise SystemExit(1)
