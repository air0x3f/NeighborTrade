import argparse,collections,json,re
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('--root',type=Path,required=True);a=p.parse_args();r=a.root.resolve();base=r/'backend/src/main/java/com/neighbortrade/module'
if not base.is_dir():raise SystemExit('Missing NeighborTrade modules')
modules=collections.defaultdict(list);edges=set();routes=[];violations=[]
for file in sorted(base.rglob('*.java')):
    if file.name=='package-info.java':continue
    module=file.relative_to(base).parts[0];text=file.read_text(encoding='utf-8-sig');modules[module].append(str(file.relative_to(r)))
    imports=re.findall(r'^import\s+([^;]+);',text,re.M)
    for imported in imports:
        match=re.match(r'com\.neighbortrade\.module\.([a-z]+)\.',imported)
        if match and match.group(1)!=module:edges.add((module,match.group(1)))
        if '/controller/' in file.as_posix() and '.repository.' in imported:violations.append(str(file.relative_to(r))+': Controller imports Repository')
        if '/repository/' in file.as_posix() and ('.controller.' in imported or '.service.' in imported):violations.append(str(file.relative_to(r))+': Repository imports upper layer')
    if '@RestController' in text:
        root=re.search(r'@RequestMapping\(\s*"([^"]*)"',text);prefix=root.group(1) if root else ''
        for match in re.finditer(r'@(Get|Post|Put|Delete|Patch)Mapping(?:\(([^)]*)\))?',text):
            suffix=re.search(r'"([^"]*)"',match.group(2) or '')
            routes.append({'method':match.group(1).upper(),'path':prefix+(suffix.group(1) if suffix else ''),'source':str(file.relative_to(r))})
graph={m:[b for a,b in edges if a==m] for m in modules};visiting=set();visited=set()
def walk(node):
    if node in visiting:violations.append('Business module dependency cycle includes '+node);return
    if node in visited:return
    visiting.add(node)
    for target in graph.get(node,[]):walk(target)
    visiting.remove(node);visited.add(node)
for node in graph:walk(node)
result={'modules':dict(modules),'edges':sorted(edges),'routeCandidates':routes,'violations':violations,'limitations':'Regex source inventory, not a full Java AST; verify actual methods/paths using OpenApiExportIntegrationTest.'}
out=r/'docs/architecture/generated';out.mkdir(parents=True,exist_ok=True);(out/'code-inventory.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
lines=['# 真实源码盘点','', '自动生成；包占位不算已实现模块。路由为候选，正式覆盖依据运行时测试。','','| 模块 | Java 文件数 |','|---|---|']+[f'| {m} | {len(files)} |' for m,files in sorted(modules.items())]
lines+=['','## 业务模块依赖','']+[f'- {a} → {b}' for a,b in sorted(edges)]+['','## 路由候选','','| 方法 | 路由 | 源文件 |','|---|---|---|']+[f"| {x['method']} | {x['path']} | {x['source']} |" for x in routes]
lines+=['','## 需要处理的问题','']+(violations or ['未检测到循环依赖或 Controller/Repository 越层导入；这不替代运行时与业务规则验证。'])
(out/'code-inventory.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')
(out/'module-dependencies.mmd').write_text('flowchart LR\n'+'\n'.join(f'  {a} --> {b}' for a,b in sorted(edges))+'\n',encoding='utf-8')
print(json.dumps({'implementedModulePackages':len(modules),'moduleCounts':{m:len(f) for m,f in modules.items()},'businessEdges':sorted(edges),'routeCandidates':len(routes),'violations':violations},ensure_ascii=False))
if violations:raise SystemExit(1)
