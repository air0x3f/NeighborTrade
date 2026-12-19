"""Only for the isolated V12 demo. Creates labeled trades over loopback HTTP."""
from pathlib import Path
import sys,json,os,time,uuid,urllib.request,urllib.error,datetime as dt
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from demo_endpoint import demo_url,open_with_retry
from demo_state import write_state
os.environ.update(COMPOSE_PROJECT_NAME='neighbortrade-v12',FRONTEND_PORT='18013',NT_SECRET_PREFIX='v12/',NT_LOCAL_TAG='v12',COMPOSE_FILE=str(ROOT/'docker-compose.yml'))
base=demo_url(ROOT)
if base!='http://127.0.0.1:18013':raise SystemExit("Unexpected demo stack")
folder=ROOT/'.secrets/v12'
accounts=json.loads((folder/'demo-accounts.json').read_text(encoding='utf8'))
statefile=folder/'qa.json'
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
    row=call(owner,'/products','POST',dict(categoryId='1105',title='演示闲置 · '+title,description='本地课程演示物品，专用于验证社区与交易评价流程。',intentType=kind,price=price,exchangeTerms='同类文具交换' if kind=='EXCHANGE' else None,conditionCode='GOOD',defects='样例物品',usageDescription='本地演示',provinceCode='310000',cityCode='310100',districtCode='310101',locationText='上海市 黄浦区'))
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
    if k+'Id' not in state:
        if k=='I':
            target=publish('itemI','换物手账','seller','EXCHANGE')
            offer=publish('offerI','换物笔筒','buyer','EXCHANGE')
            eid=save('swap',call('buyer','/exchanges','POST',dict(targetProductId=target,offeredProductId=offer,message='演示完整换物',idempotencyKey=str(uuid.uuid4()))))
            call('seller','/exchanges/'+eid+'/accept','POST')
            rid=call('buyer','/exchanges/'+eid)['firstReservationId']
        else:
            if k=='J':
                items=[publish('itemJ1','组合绘本甲'),publish('itemJ2','组合绘本乙')]
                order=call('buyer','/reservation-bundles','POST',dict(productIds=items,key=str(uuid.uuid4()),message='演示组合预约'))
            else:
                item=publish('item'+k,'读书手账' if k=='G' else '单方评价示例')
                order=call('buyer','/reservations','POST',dict(productId=item,requestMessage='课程演示预约'))
            rid=order['summary']['id']
            call('seller','/seller/reservations/'+str(rid)+'/accept','POST')
        save(k+'Id',rid)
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
if __name__=='__main__':
    for item in sys.argv[1:]:
        if item=='complete':
            order=call('buyer','/reservations/'+sys.argv[2])
            assert str(order['summary']['productId'])==state['P']
            save('QId',sys.argv[2]);trade('Q');break
        elif item in ['I','J','G','H']:trade(item)
        elif item in ['E','F','P','OFF']:publish(item,dict(E='上新日记本',F='静默上新画册',P='降价演示绘本',OFF='取消关注后的发布')[item])
        elif item=='peer':publish('peer','相似演示绘本','seller2')
        elif item=='T':publish('T','降价通知专项绘本')
        elif item in ('discount','discountT'):
            pid=state['T' if item=='discountT' else 'P'];url='/my/products/'+pid
            old=call('seller',url)
            if old['listingStatus']=='LISTED' and old['price']>60:call('seller',url+'/delist','POST')
            old=call('seller',url)
            if old['price']>60:
                fields='title description conditionCode intentType defects usageDescription provinceCode cityCode districtCode locationText'.split()
                call('seller','/products/'+pid,'PUT',dict(**{k:old[k] for k in fields},price=60,categoryId='1105',expectedUpdatedAt=old['updatedAt']))
                call('seller',url+'/submit-audit','POST')
            if call('seller',url)['auditStatus']!='APPROVED':call('auditor','/auditor/products/'+pid+'/approve','POST',dict(note='本地演示降价审核'))
            if call('seller',url)['listingStatus']!='LISTED':call('seller',url+'/list','POST')
            assert call('seller',url)['price']==60
        else:raise SystemExit("unknown demo")
