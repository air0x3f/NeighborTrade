"""Only for the isolated V13 demo. Creates labeled trades over loopback HTTP."""
from pathlib import Path
import sys,json,os,time,uuid,urllib.request,urllib.error,datetime as dt
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from demo_endpoint import demo_url,open_with_retry
from demo_state import write_state
os.environ.update(COMPOSE_PROJECT_NAME='neighbortrade-v13',FRONTEND_PORT='18014',NT_SECRET_PREFIX='v13/',NT_LOCAL_TAG='v13',COMPOSE_FILE=str(ROOT/'docker-compose.yml'))
base=demo_url(ROOT)
if base!='http://127.0.0.1:18014':raise SystemExit("Unexpected demo stack")
folder=ROOT/'.secrets/v13'
accounts=json.loads((folder/'demo-accounts.json').read_text(encoding='utf8'))
statefile=folder/'trading.json'
state=json.loads(statefile.read_text()) if statefile.exists() else {}
tokens={}
def call(who,path,method="GET",body=None,extra=None):
    if who and who not in tokens:
        a=accounts[who]
        tokens[who]=call(None,'/auth/login','POST',dict(identifier=a['username'],password=a['password']))['accessToken']
    h={'Accept':'application/json',**(extra or {})}
    if who:h['Authorization']='Bearer '+tokens[who]
    if body is not None and not isinstance(body,bytes):
        body=json.dumps(body).encode();h['Content-Type']='application/json'
    try:
        with open_with_retry(urllib.request.Request(base+'/api'+path,data=body,headers=h,method=method)) as r:
            return json.load(r)['data']
    except urllib.error.HTTPError as e:
        print(method,path,e.code,e.read()[:120]);raise
def save(key,val):
    state[key]=str(val);write_state(statefile,state);return str(val)
def publish(key,title,owner='seller',kind='SALE',price=88):
    if key in state:return state[key]
    row=call(owner,'/products','POST',dict(categoryId='1105',title='演示闲置 · '+title,description='本地课程演示物品，专用于验证正式报价与组合交易流程。',intentType=kind,price=price,negotiable=kind=="SALE",bundleOffer=kind=="SALE",offerNote="欢迎说明期望的交接时间",exchangeTerms='同类文具交换' if kind=='EXCHANGE' else None,conditionCode='GOOD',defects='样例物品',usageDescription='本地演示',provinceCode='310000',cityCode='310100',districtCode='310101',locationText='上海市 黄浦区'))
    pid=str(row['id']);url='/my/products/'+pid
    b='nt'+uuid.uuid4().hex
    body=(f'--{b}\r\nContent-Disposition: form-data; name="file"; filename="sample.png"\r\nContent-Type: image/png\r\n\r\n').encode()+(ROOT/f'demo/assets/illustration-{1+len(state)%5}.png').read_bytes()+f'\r\n--{b}--\r\n'.encode()
    call(owner,url+'/images','POST',body,{'Content-Type':'multipart/form-data; boundary='+b,'Idempotency-Key':str(uuid.uuid4())})
    call(owner,url+'/submit-audit','POST')
    call('auditor','/auditor/products/'+pid+'/approve','POST',dict(note='明显标注的课程演示物品'))
    call(owner,url+'/list','POST')
    print('listed',key)
    return save(key,pid)
def trade(k):
    if k+'Done' in state:return
    url='/reservations/'+state[k+'Id']
    if not call('seller',url+'/trade-arrangements'):
        start=dt.datetime.now(dt.timezone.utc).replace(microsecond=0)+dt.timedelta(days=2+ord(k)-ord('G'))
        call('seller',url+'/trade-arrangements','POST',dict(expectedLatestVersion=0,tradeMethod='IN_PERSON',handoverAt=start.isoformat(),handoverEndAt=(start+dt.timedelta(minutes=40)).isoformat(),handoverLocation='演示服务台',contactNote='演示',importantTerms='仅测试双向交接',notes='演示'))
    a=call('seller',url+'/trade-arrangements')[0]
    for role in ['buyer','seller']:
        if not a.get(role+'ConfirmedAt'):call(role,'/trade-arrangements/'+str(a['id'])+'/confirm','POST')
    for role in ['buyer','seller']:
        receipt=call(role,url+'/completion-confirmations')
        if not receipt.get(role+'ConfirmedAt'):call(role,url+'/completion-confirmations','POST',dict(expectedContext=receipt['confirmationContext']))
    assert call('seller',url)['summary']['status']=='COMPLETED'
    save(k+'Done',1);print('completed',k)

if __name__=="__main__":
    for k in sys.argv[1:]:
        if k=="seed":
            for key,title,price in [('A','胡桃木书架',500),('F','阅读灯',160),('G','机械计时器',160),('H','折叠桌',220),('I','折叠椅',210),('J1','旅行背包',150),('J2','轻便水壶',80),('J3','运动腕表',120),('K1','木质托盘',90),('K2','榉木杯垫',50),('L','复古相机',500),('N','收纳盒',110),('S','帆布包',160),('T','蓝牙耳机',180),('U','画板',190),('V','窗帘',230),('live','咖啡机',380)]:
                publish(key,title,price=price)
            publish('O1','签字笔','buyer','EXCHANGE',0)
            publish('O2','折页笔记本','seller','EXCHANGE',0)
        else:
            assert k in ('A','O','T','J')
            trade(k)
