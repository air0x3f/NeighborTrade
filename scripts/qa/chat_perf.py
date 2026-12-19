"""Bounded V12 loopback test only. Requires websockets >= 15, synthetic actors."""
from chat_demo import call, accounts, base, time, sys, uuid, json, ROOT
from websockets.sync.client import connect
from websockets.exceptions import InvalidStatus
from concurrent.futures import ThreadPoolExecutor
from contextlib import ExitStack, contextmanager
from statistics import mean
from math import ceil

A, B = 'buyer2', 'seller2'
now = time.perf_counter
uid = lambda a: str(accounts[a]['id'])
path = lambda b: '/chat/peers/'+uid(b)
msg = lambda b: path(b)+'/messages'
tag = '演示测量 '+uuid.uuid4().hex[:8]+' '
def send(a,b,i):
    return call(a,msg(b),'POST',dict(request=str(uuid.uuid4()),body=tag+str(i)))['seq']

@contextmanager
def ws(a, key=None, origin=base):
    ticket=key or call(a,'/chat/ticket','POST')
    with connect(base.replace('http:', 'ws:')+'/api/chat/socket',origin=origin,
        subprotocols=['nt.v1',ticket],proxy=None,open_timeout=5,close_timeout=2) as conn:
        assert json.loads(conn.recv(timeout=5))['type']=='CONNECTION_READY'
        yield conn

def stats(values):
    vals=sorted(x*1000 for x in values)
    return [round(x,2) for x in (mean(vals),vals[ceil(len(vals)*.5)-1],vals[ceil(len(vals)*.95)-1],max(vals))]

def history():
    call(B,'/my/community/following/'+uid(A),'PUT')
    call(A,'/my/community/following/'+uid(B),'PUT')
    start=call(B,path(A)).get('latest',0)
    initial=call(B,'/chat/unread')['chat']
    times=[]
    for i in range(1000):
        t=now()
        assert send(A,B,i)==start+i+1
        times.append(now()-t)
        if (i+1)%100==0:print('committed',i+1,stats(times))
        time.sleep(max(0,.09-(now()-t)))
    t=now()
    with ws(B):
        data=[]
        while len(data)<1000:
            rows=call(B,msg(A)+('?before='+str(data[-1]['seq']) if data else ''))
            assert rows
            data.extend(rows)
        elapsed=now()-t
    data=data[:1000]
    assert [r['body'] for r in reversed(data)]==[tag+str(i) for i in range(1000)]
    assert len({r['id'] for r in data})==1000
    assert call(B,'/chat/unread')['chat']==initial+1000
    print('1000 verified, unread +1000; reconnect & 25 pages ms',round(elapsed*1000,2))

def sockets():
    for user in accounts:
        call(user,'/chat/unread')
        time.sleep(.53)
    key=call(A,'/chat/ticket','POST')
    with ws(A,key):pass
    expired=call(A,'/chat/ticket','POST')
    def denied(k,origin=base):
        try:
            with ws(A,k,origin):raise AssertionError('unexpected acceptance')
        except InvalidStatus:pass
    denied(key)
    denied(call(A,'/chat/ticket','POST'),'https://invalid.example')
    denied('t.'+str(uuid.uuid4()))
    for size in (10,30,50):
        with ExitStack() as stack:
            conns=[stack.enter_context(ws(list(accounts)[i%len(accounts)])) for i in range(size)]
            time.sleep(1.1)
            for sock in conns:sock.send('ping')
            for sock in conns:assert json.loads(sock.recv(timeout=4))['type']=='pong'
            print('concurrent ready + pong',size)
    for i in range(12):
        with ws(B):pass
    start=now()
    with ws(B) as sock,ws(B) as other:
        print('12 cycles; connect two ms',round((now()-start)*1000,2))
        ack=[];push=[];e2e=[];tail=[]
        for i in range(100):
            t=now();seq=send(A,B,i);done=now()
            assert json.loads(sock.recv(timeout=4))['seq']==seq
            event=now()
            assert json.loads(other.recv(timeout=4))['seq']==seq
            rows=call(B,msg(A)+'?after='+str(seq-1))
            assert rows[0]['body']==tag+str(i)
            ack.append(done-t);push.append(event-t);tail.append(event-done);e2e.append(now()-t)
        for k,v in zip(['HTTP','start-to-event','ACK-to-event','end-to-end'],[ack,push,tail,e2e]):print(k,stats(v))
    time.sleep(1+max(0,21-(now()-start)))
    denied(expired)
    print('single-use, wrong origin, invalid, expired rejected')

def mixed():
    call(A,'/chat/unread');call(B,'/chat/unread')
    with ThreadPoolExecutor(4) as pool:
        seq=[]
        for i in range(20):
            pair=[pool.submit(send,a,b,i) for a,b in [(A,B),(B,A)]]
            seq+=list(f.result() for f in pair)
            time.sleep(.095)
        assert sorted(seq)==list(range(min(seq),min(seq)+40))
        print('bidirectional 40 ordered')
        time.sleep(1)
        tasks=[pool.submit(send,a,b,'parallel') for a,b in [(A,B),(B,A),('buyer','seller'),('seller','buyer')]]
        assert all(f.result() for f in tasks)
        print('two pairs concurrent')
        def picture():
            h='chat'+uuid.uuid4().hex
            content=(f'--{h}\r\nContent-Disposition: form-data; name="request"\r\n\r\n{uuid.uuid4()}\r\n--{h}\r\nContent-Disposition: form-data; name="file"; filename="sample.png"\r\nContent-Type: image/png\r\n\r\n').encode()+(ROOT/'demo/assets/illustration-2.png').read_bytes()+f'\r\n--{h}--\r\n'.encode()
            return call(A,path(B)+'/images','POST',content,{'Content-Type':'multipart/form-data; boundary='+h})
        lat=[]
        for i in range(5):
            image=pool.submit(picture)
            t=now();send(B,A,'image '+str(i));lat.append(now()-t)
            assert image.result()['seq']
        print('5 pictures + 5 texts',stats(lat))
if __name__=='__main__':
    assert base=='http://127.0.0.1:18013'
    {'history':history,'sockets':sockets,'mixed':mixed}[sys.argv[1]]()
