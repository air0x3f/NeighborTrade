"""Seed labeled sample products through the running local Compose API, without database writes."""
from pathlib import Path
from demo_endpoint import demo_url, open_with_retry
from demo_state import write_state
import json, uuid, urllib.request, urllib.parse

ROOT = Path(__file__).resolve().parent.parent


def sample_intent(index: int) -> dict:
    # Seller's first and third items can still be reserved together.
    if index == 2:
        return {"intentType": "EXCHANGE", "price": 24, "exchangeTerms": "希望换一本阅读笔记或同等实用的文具。"}
    if index == 3:
        return {"intentType": "GIFT", "price": 0}
    return {"intentType": "SALE", "price": index * 12}


def main(*, benchmark=False):
    base = demo_url(ROOT)
    from prepare_secrets import secret_folder
    folder=secret_folder(ROOT)
    credentials = json.loads((folder / 'demo-accounts.json').read_text(encoding='utf-8'))
    if benchmark and folder.name != 'v19':
        raise SystemExit('Benchmark fixtures require the V19 isolated stack')
    saved = folder / ('quality-products.json' if benchmark else 'demo-products.json')
    state = json.loads(saved.read_text(encoding='utf-8')) if saved.exists() else {}
    def call(path, method='GET', body=None, token=None, headers=None):
        h = {'Accept': 'application/json', **(headers or {})}
        if token: h['Authorization'] = 'Bearer ' + token
        if body is not None and not isinstance(body, bytes):
            body = json.dumps(body, ensure_ascii=False).encode(); h['Content-Type'] = 'application/json'
        with open_with_retry(urllib.request.Request(base + path, data=body, headers=h, method=method)) as response:
            return json.load(response)['data']
    tokens = {role: call('/api/auth/login', 'POST', {'identifier': data['username'], 'password': data['password']})['accessToken'] for role, data in credentials.items() if not benchmark or role in ('seller','auditor')}
    samples = [('seller', '阅读笔记', '1105'), ('buyer', '桌面阅读灯', '1002'), ('seller', '折叠椅', '1103'), ('buyer', '无线键盘', '1102'), ('seller', '待审核笔记本', '1106')]
    if benchmark:
        samples = [('seller', f'性能演示 1901-{i:03} ' + '折叠书架' * (12 if i % 10 == 0 else 1), '1103') for i in range(100)]
    for index, (owner, title, category) in enumerate(samples, 1):
        key = str(index)
        if key not in state:
            product = call('/api/products', 'POST', {'categoryId': category, 'title': '本地演示样例 · ' + title, 'description': '用于本项目功能验证的示意样例，不是真实在售物品。可用于演示预约、换物及平台处理流程。', **sample_intent(1 if benchmark else index), 'conditionCode': 'GOOD', 'defects': '示意样例，无真实物品', 'usageDescription': '仅供本地演示', 'provinceCode': '310000', 'cityCode': '310100', 'districtCode': '310101', 'locationText': '上海市 黄浦区'}, tokens[owner])
            state[key] = {'id': str(product['id']), 'owner': owner, 'imageUploaded': False, 'submitted': False, 'approved': False, 'listed': False}
            write_state(saved, state)
        item = state[key]; pid = item['id']; token = tokens[owner]
        def save(): write_state(saved, state)
        if not item['imageUploaded']:
            boundary = 'demo-' + uuid.uuid4().hex
            body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="sample.png"\r\nContent-Type: image/png\r\n\r\n').encode() + (ROOT / f'demo/assets/illustration-{1 if benchmark else index}.png').read_bytes() + f'\r\n--{boundary}--\r\n'.encode()
            call('/api/my/products/' + pid + '/images', 'POST', body, token, {'Content-Type': 'multipart/form-data; boundary=' + boundary, 'Idempotency-Key': str(uuid.uuid4())})
            item['imageUploaded'] = True; save()
        if not item['submitted']:
            call('/api/my/products/' + pid + '/submit-audit', 'POST', token=token); item['submitted'] = True; save()
        if benchmark or index < 5:
            if not item['approved']:
                call('/api/auditor/products/' + pid + '/approve', 'POST', {'note': '明确标注的本地演示样例，仅验证流程'}, tokens['auditor']); item['approved'] = True; save()
            if not item['listed']:
                call('/api/my/products/' + pid + '/list', 'POST', token=token); item['listed'] = True; save()
    if folder.name in ('v11c','v12','v13','v13r1','v14','v15','v16','v17','v18','v19','v20','v20-source','v20-zip','v20-restore','v20-package'):
        print('Variant samples ready.');return
    results = []
    for year in (2026, 2027):
        results.append({'year': year, 'result': call(f'/api/admin/calendars/{year}/verify-source', 'POST', token=tokens['admin'])})
    evidence = ROOT / 'docs/quality/calendar-runtime-verification.json'
    evidence.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding='utf-8')
    print('Five clearly labeled sample products prepared through real APIs; four listed and one awaiting audit. Runtime calendar verification recorded without credentials.')

if __name__ == '__main__': main()
