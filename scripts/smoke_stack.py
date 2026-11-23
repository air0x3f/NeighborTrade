"""Read-only HTTP acceptance checks for the real Nginx/API boundary."""
import argparse,json,time,urllib.request,urllib.error

def smoke(base:str,wait:int):
    if not base.startswith(('http://127.0.0.1:','http://localhost:')):raise ValueError('Use a local deployment URL for this smoke check')
    deadline=time.monotonic()+wait
    while True:
        try:
            with urllib.request.urlopen(base+'/api/categories/tree',timeout=5) as response:categories=json.load(response)
            assert categories['code']=='OK' and len(categories['data'])>0
            break
        except (OSError,ValueError,AssertionError,KeyError):
            if time.monotonic()>=deadline:raise RuntimeError('Backend/API did not become ready within the check window')
            time.sleep(1)
    with urllib.request.urlopen(base+'/trades/123',timeout=5) as response:
        assert response.status==200 and b'id="app"' in response.read(),'Missing SPA fallback'
    try:
        urllib.request.urlopen(base+'/api/my/products',timeout=5)
        raise AssertionError('Protected product API unexpectedly public')
    except urllib.error.HTTPError as error:assert error.code==401,'Expected authentication to remain enforced'
    print('PASS: real category query, SPA deep route, anonymous protected request rejected. No user data was modified.')
if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--url',default='http://127.0.0.1:18000');parser.add_argument('--wait',type=int,default=120);args=parser.parse_args()
    smoke(args.url.rstrip('/'),max(1,min(args.wait,300)))
