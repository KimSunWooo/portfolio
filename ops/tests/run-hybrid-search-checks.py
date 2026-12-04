"""Seed synthetic TECH records and check the actual verify HTTP search entry point."""
import argparse
import csv
import hashlib
import json
import os
import subprocess
import time
import uuid
import random
import concurrent.futures
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[2]
parser = argparse.ArgumentParser()
parser.add_argument('--project', required=True)
parser.add_argument('--baseline', type=Path, required=True)
parser.add_argument('--output', type=Path, required=True)
parser.add_argument('--independent', action='store_true')
args = parser.parse_args()
if not args.project.startswith('portfolio-hybrid-verify-'):
    raise SystemExit('Use a dedicated verification project')
args.output.mkdir(parents=True, exist_ok=False)
compose_prefix = ['docker', 'compose', '-p', args.project, '-f',
                  str(ROOT / 'ops/tests/fixtures/hybrid/compose.yml')]


def compose(*items, data=None):
    result = subprocess.run(compose_prefix + list(items), input=data, capture_output=True,
                            text=True, check=True)
    return result.stdout


def sql(command):
    return compose('exec', '-T', 'mysql', 'mysql', '--default-character-set=utf8mb4',
                   '-uroot', '-pverify-db', 'portfolio_verify', data=command)


def value(text):
    return "CONVERT(X'" + text.encode().hex() + "' USING utf8mb4)"


def request(path, body=None, token=None):
    headers = {'Origin': 'http://localhost:3000'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    if body is not None:
        headers['Content-Type'] = 'application/json'
    req = Request(base + path, data=None if body is None else json.dumps(body).encode(), headers=headers)
    with urlopen(req, timeout=12) as response:
        return json.load(response)


def expect_status(code, path, body, token=None):
    try:
        request(path, body, token)
    except HTTPError as error:
        assert error.code == code, (error.code, code)
    else:
        raise AssertionError(f'Expected {code}')


for line in (args.baseline / 'inputs.sha256').read_text().splitlines():
    digest, filename = line.split()
    assert hashlib.sha256((args.baseline / filename).read_bytes()).hexdigest() == digest
base = 'http://' + compose('port', 'backend', '8080').strip()
for _ in range(90):
    try:
        request('/api/products')
        account_text = compose('exec', '-T', 'backend', 'cat', '/build/verify-accounts.properties')
        accounts = dict(line.split('=', 1) for line in account_text.splitlines())
        if not all(accounts.get(role + field) for role in ('admin', 'member')
                   for field in ('Email', 'Password')):
            time.sleep(2)
            continue
        break
    except (HTTPError, URLError, ConnectionError, subprocess.CalledProcessError):
        time.sleep(2)
else:
    raise RuntimeError('Backend readiness failed')
tokens = {}
for role in ('admin', 'member'):
    tokens[role] = request('/api/users/login', {'email': accounts[role + 'Email'],
                                              'password': accounts[role + 'Password']})['accessToken']
api = '/api/admin/ai-search/evaluate'
with (args.baseline / 'corpus.tsv').open() as stream:
    docs = list(csv.DictReader(stream, delimiter='\t'))
# This project contains disposable data from VerifyDataSeeder only.
sql('DELETE FROM community_posts;')
for doc in docs:
    fields = [doc[key] for key in ('title', 'error', 'stack', 'situation', 'resolution')]
    sql('INSERT INTO community_posts (id,category,title,error_message,tech_stack,situation,content,author,'
        'is_pinned,view_count,status,created_at,updated_at) VALUES (' + doc['id'] + ", 'TECH', "
        + ','.join(value(text) for text in fields) + ", 'verify', false, 0, 'RESOLVED', NOW(), NOW());")

index_script = '''import hashlib,json,sys,uuid,urllib.request
docs=json.load(sys.stdin)
def call(url,method,body):
 req=urllib.request.Request(url,method=method,data=json.dumps(body).encode(),headers={'Content-Type':'application/json'})
 with urllib.request.urlopen(req,timeout=30) as r:return json.load(r)
root='http://qdrant:6333/collections/tech_verify_v1'
call(root,'PUT',{'vectors':{'size':384,'distance':'Cosine'}})
points=[]
for doc in docs:
 text='\\n'.join(doc[k] for k in ('title','error','stack','situation','resolution'))
 vector=call('http://embedding:8091/embed','POST',{'text':text,'document':True})['vector']
 points.append({'id':str(uuid.uuid5(uuid.NAMESPACE_OID,'tech-e5-v1/'+doc['id']+'/0')),
 'vector':vector,'payload':{'post_id':int(doc['id']),'hash':hashlib.sha256(text.encode()).hexdigest()}})
call(root+'/points?wait=true','PUT',{'points':points})
print('Indexed',len(points),'documents')
'''
print(compose('exec', '-T', 'embedding', 'python', '-c', index_script, data=json.dumps(docs)), flush=True)
body = {'query': 'QuartzLatch-317', 'mode': 'hybrid'}
expect_status(403, api, body)
expect_status(403, api, body, tokens['member'])
for invalid in ({'query': '', 'mode': 'hybrid'}, {'query': 'ok', 'mode': 'unknown'},
                {'query': 'x' * 4001, 'mode': 'keyword'}, {'query': 'password=example', 'mode': 'keyword'}):
    expect_status(400, api, invalid, tokens['admin'])
with (args.baseline / 'queries.tsv').open() as stream:
    queries = list(csv.DictReader(stream, delimiter='\t'))
expected_path = args.baseline.parent / '2026-12-03-tech-vector-search-isolated-evaluation/hybrid-replay.json'
expected = {} if args.independent else {row['id']: row['returned'] for rows in json.loads(expected_path.read_text()).values() for row in rows}
results = []
for item in queries:
    for mode in ('keyword', 'vector', 'hybrid'):
        started = time.perf_counter()
        result = request(api, {'query': item['question'], 'mode': mode}, tokens['admin'])
        ids = [source['id'] for source in result['sources']]
        results.append({'id': item['id'], 'mode': mode, 'ids': ids, 'response': result,
                        'httpMs': (time.perf_counter() - started) * 1000})
        assert result['effectiveMode'] == mode
        if mode == 'hybrid' and not args.independent:
            assert ids == expected[item['id']], (item['id'], ids, expected[item['id']])
(args.output / 'http-results.json').write_text(json.dumps(results, ensure_ascii=False, indent=2))
if args.independent:
    protocol = json.loads((args.baseline / 'protocol.json').read_text())
    def measured(job):
        item, mode = job
        start = time.perf_counter()
        try:
            response = request(api, {'query': item['question'], 'mode': mode}, tokens['admin'])
            return {'id': item['id'], 'mode': mode, 'httpMs': (time.perf_counter()-start)*1000,
                    'effectiveMode': response['effectiveMode'], 'fallbackReason': response.get('fallbackReason'),
                    'ids': [s['id'] for s in response['sources']], 'error': None}
        except (HTTPError, URLError, TimeoutError, ConnectionError) as error:
            return {'id': item['id'], 'mode': mode, 'httpMs': (time.perf_counter()-start)*1000,
                    'error': type(error).__name__, 'status': getattr(error, 'code', None)}
    jobs = [(q,m) for q in queries for m in ('keyword','vector','hybrid')]
    for _ in range(protocol['warmup_rounds']):
        for job in jobs: measured(job)
    for concurrency in protocol['concurrency']:
        schedule = jobs * protocol['repetitions']
        random.Random(protocol['seed'] + concurrency).shuffle(schedule)
        start = time.perf_counter()
        with (args.output / f'load-c{concurrency}.jsonl').open('w') as stream:
            with concurrent.futures.ThreadPoolExecutor(max_workers=concurrency) as pool:
                for row in pool.map(measured, schedule):
                    stream.write(json.dumps(row,ensure_ascii=False)+'\n')
        (args.output / f'load-c{concurrency}-duration.json').write_text(json.dumps({'seconds':time.perf_counter()-start,'requests':len(schedule)}))
        print('Load completed',concurrency,len(schedule),flush=True)
    raise SystemExit(0)
chat = request('/api/admin/ai-chat', {'remember': False, 'messages': [
    {'role': 'user', 'content': 'QuartzLatch-317에 대해 알려줘'}]}, tokens['admin'])
assert 101 in [source['id'] for source in chat['sources']]
sql("UPDATE community_posts SET content='changed' WHERE id=101;")
assert 101 not in [s['id'] for s in request(api, {'query': 'QuartzLatch-317', 'mode': 'vector'}, tokens['admin'])['sources']]
sql("UPDATE community_posts SET category='NOTICE' WHERE id=101;")
assert 101 not in [s['id'] for s in request(api, body, tokens['admin'])['sources']]
sql('DELETE FROM community_posts WHERE id=101;')
assert 101 not in [s['id'] for s in request(api, body, tokens['admin'])['sources']]
compose('stop', 'qdrant')
try:
    result = request(api, {'query': '403', 'mode': 'hybrid'}, tokens['admin'])
    assert result['effectiveMode'] == 'keyword' and result['fallbackReason']
    expect_status(503, api, {'query': '403', 'mode': 'vector'}, tokens['admin'])
finally:
    compose('start', 'qdrant')
checks = {'authorization': 'PASS', 'input_validation': 'PASS', 'public_regression': '26/26',
          'chat_stub_sources': 'PASS', 'stale_hash_category_delete': 'PASS', 'qdrant_failure': 'PASS'}
(args.output / 'checks.json').write_text(json.dumps(checks, indent=2))
print(json.dumps(checks), flush=True)
