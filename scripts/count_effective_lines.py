"""Approximate physical code lines after removing comments; not authorship or coverage."""
from pathlib import Path
import argparse,json,re

def code_lines(text):
    text=re.sub(r'<!--.*?-->','',text,flags=re.S)
    kept=[];block=False;quote=None;escape=False;i=0
    while i<len(text):
        c=text[i];n=text[i:i+2]
        if block:
            if n=='*/':block=False;i+=2;continue
            if c=='\n':kept.append(c)
        elif quote:
            kept.append(c)
            if escape:escape=False
            elif c=='\\':escape=True
            elif c==quote:quote=None
        elif n=='/*':block=True;i+=2;continue
        elif n=='//':
            j=text.find('\n',i)
            if j<0:break
            i=j;continue
        else:
            kept.append(c)
            if c in "\"'`":quote=c
        i+=1
    return sum(bool(line.strip()) for line in ''.join(kept).splitlines())

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--root',type=Path,default=Path(__file__).resolve().parent.parent);parser.add_argument('--output',type=Path);a=parser.parse_args();root=a.root.resolve()
    rows=[]
    for folder,suffixes in [('backend/src/main/java',{'.java'}),('frontend/src',{'.ts','.vue','.css'})]:
        for file in sorted((root/folder).rglob('*')):
            if not file.is_file() or file.suffix not in suffixes or '.test.' in file.name or file.name=='package-info.java' or file.name.endswith('.d.ts'):continue
            rows.append({'path':file.relative_to(root).as_posix(),'lines':code_lines(file.read_text(encoding='utf-8'))})
    result={'method':'approximate nonblank physical lines with lexical comment stripping; integrated application source only; not authorship, statement count, or coverage','backendJava':sum(x['lines'] for x in rows if x['path'].startswith('backend/')),'frontend':sum(x['lines'] for x in rows if x['path'].startswith('frontend/')),'files':rows};result['total']=result['backendJava']+result['frontend']
    if a.output:
        p=(root/a.output).resolve()
        if not p.is_relative_to(root/'docs/quality'):raise SystemExit('Evidence output must stay under docs/quality')
        p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps({k:v for k,v in result.items() if k!='files'},ensure_ascii=False))
if __name__=='__main__':main()
