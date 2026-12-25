"""Local-only HTTP checks for the disposable cluster started by local.sh."""
import concurrent.futures
import json
import os
import secrets
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
import uuid

if not __debug__ or not os.getenv('SG_WORK') or os.environ.get('PGHOST') != os.environ['SG_WORK']:
    raise RuntimeError('Run local.sh with Python assertions enabled')
base = 'http://127.0.0.1:' + os.environ['SERVER_PORT'] + '/api/'



def sql(command):
    return subprocess.check_output(['psql', '-XqAt', '-v', 'ON_ERROR_STOP=1'],
                                   input=command, text=True).strip()


def call(method, path, token=None, body=None, expected=200):
    headers = {'Content-Type': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    request = urllib.request.Request(base + path, json.dumps(body).encode() if body else None,
                                     headers, method=method)
    try:
        response = urllib.request.urlopen(request, timeout=15)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        data = response.read()
        if expected is None:
            return response.status, data
        assert response.status == expected, (method, path, response.status)
        if expected == 403:
            assert not data
        return json.loads(data) if data else None


def race(*actions):
    barrier = threading.Barrier(len(actions))

    def run(action):
        barrier.wait(timeout=10)
        return action()

    with concurrent.futures.ThreadPoolExecutor(len(actions)) as pool:
        return list(pool.map(run, actions))


def concurrent_checks():
    payload = {'requestId': str(uuid.uuid4()), 'body': 'original'}
    results = race(*([lambda: call('POST', path, author, payload, 202)['id']] * 8))
    assert len(set(results)) == 1
    post = str(results[0])
    assert sql("SELECT count(*) FROM posts") == '1'
    review = 'moderation/posts/' + post + '/review'
    decision = {'revision': 1, 'decision': 'EPISODE_ONLY'}
    call('POST', review, mod, decision)
    target = path + '/' + post
    race(*([lambda: call('PUT', target + '/reaction', reader, {'reaction': 'LIKE'}, 204)] * 8))
    assert sql("SELECT count(*) FROM post_reactions") == '1'
    edits = race(*[lambda n=n: call('PUT', target, author,
                                    {'expectedRevision': 1, 'body': 'edited ' + str(n)}, None)[0]
                   for n in range(4)])
    assert sorted(edits) == [200, 409, 409, 409]
    assert call('GET', path, reader)['items'] == []
    review_status, edit_status = race(
        lambda: call('POST', review, mod, dict(decision, revision=2), None)[0],
        lambda: call('PUT', target, author, {'expectedRevision': 2, 'body': 'future marker'}, None)[0])
    assert review_status in (200, 409) and edit_status == 200
    assert call('GET', path, reader)['items'] == []
    assert sql("SELECT count(*) FROM post_revisions") == '3'
    print('Concurrent checks passed. 8 submits, 8 likes, 4 edits, review/edit statuses',
          review_status, edit_status)


def seed_posts():
    sql("""
    INSERT INTO discussions(episode_id) VALUES (6);
    INSERT INTO posts(episode_id,author_id,request_id)
    SELECT 6,1,md5(i::text)::uuid FROM generate_series(1,10000) i ORDER BY i;
    INSERT INTO post_revisions(post_id,revision,body)
    SELECT id,1,CASE WHEN id%5=0 OR id%5=1 THEN 'protected ' ELSE 'visible ' END || id FROM posts;
    INSERT INTO post_reviews(post_id,revision,reviewer_id,decision)
    SELECT id,1,3,CASE WHEN id%5=1 THEN 'BLOCKED' ELSE 'EPISODE_ONLY' END
    FROM posts WHERE id%5<>0;
    ANALYZE;
    """)


def baseline():
    seed_posts()
    # A title reveal is scoped to one response. It cannot unlock this episode's thread.
    call('POST', 'spoilers/episodes/6/reveal', locked)
    call('GET', path, locked, expected=403)
    assert call('GET', 'shows?query=protected')['items'] == []
    url = path + '?size=20&before=5000'
    ids = [i for i in range(4999, 4900, -1) if i % 5 >= 2][:20]

    def read():
        start = time.perf_counter_ns()
        data = call('GET', url, reader)
        elapsed = (time.perf_counter_ns() - start) / 1e6
        assert [item['id'] for item in data['items']] == ids
        assert data['nextBefore'] == ids[-1] and 'protected' not in json.dumps(data)
        return round(elapsed, 3)

    for _ in range(10):
        read()
    sql('SELECT pg_stat_statements_reset()')
    samples = [read() for _ in range(100)]
    counts = sql("""SELECT calls, split_part(query,chr(10),1) FROM pg_stat_statements
                    WHERE userid='guardian_app'::regrole AND query ILIKE 'SELECT %'
                    ORDER BY calls DESC, query""")
    query = sql("""SELECT query FROM pg_stat_statements WHERE userid='guardian_app'::regrole
                   AND query LIKE 'SELECT p.id,u.username,p.body,%'""")
    assert query and query.count('$') == 5
    plan = sql("SET ROLE guardian_app; PREPARE feed(bigint,bigint,bigint,bigint,int) AS " + query
               + "; EXPLAIN (ANALYZE, BUFFERS) EXECUTE feed(2,2,6,5000,21);")
    sql('SELECT pg_stat_statements_reset()')
    for _ in range(10):
        call('GET', url, locked, expected=403)
    denied = sql("""SELECT calls, split_part(query,chr(10),1) FROM pg_stat_statements
                    WHERE userid='guardian_app'::regrole AND query ILIKE 'SELECT %' ORDER BY query""")
    assert 'p.body' not in denied
    print('PostgreSQL', sql('SHOW server_version'))
    print('Allowed SELECT counts', counts, 'Denied SELECT counts', denied, sep=chr(10))
    print('ms in request order', samples)
    print('nearest rank p50/p95/p99 ms', *[sorted(samples)[p-1] for p in (50, 95, 99)])
    print(query, plan, sep=chr(10))


if sql('SHOW data_directory') != os.path.join(os.environ['SG_WORK'], 'db'):
    raise RuntimeError('Expected a disposable cluster')

sql("""
INSERT INTO shows(tvmaze_id,title,source_url) VALUES(1,'Night Signals','https://example.org');
INSERT INTO seasons(show_id,tvmaze_id,season_number) VALUES(1,1,1);
INSERT INTO episodes(season_id,tvmaze_id,episode_number,episode_type,aired_on)
SELECT 1,i,i,'regular',date '2020-01-01'+i FROM generate_series(1,12) i;
""")
tokens = []
accounts = {}
for name in ('Author', 'Reader', 'Moderator', 'Locked'):
    creds = {'email': name + '@example.org', 'password': secrets.token_urlsafe(24)}
    accounts[name] = creds
    call('POST', 'auth/register', body=dict(creds, username=name), expected=201)
    tokens.append(call('POST', 'auth/login', body=creds)['accessToken'])
author, reader, mod, locked = tokens
sql("""
UPDATE users SET role='MODERATOR' WHERE username='Moderator';
INSERT INTO watched_episodes SELECT u.id,e.id,now() FROM users u CROSS JOIN episodes e
WHERE u.username <> 'Locked' OR e.id <> 5;
""")
path = 'discussions/6/posts'
mode = sys.argv[1]
if mode in ('feed', 'public', 'cached'):
    from workload import measure
    seed_posts()
    measure(mode, sql, call, accounts['Reader']['password'])
elif mode in ('cache', 'uncached'):
    sql('SELECT pg_stat_statements_reset()')
    details = call('GET', 'shows/1')
    assert details['title'] == 'Night Signals'
    for _ in range(9):
        assert call('GET', 'shows/1') == details
    reads = sql("""SELECT sum(calls) FROM pg_stat_statements WHERE userid='guardian_app'::regrole
                   AND query LIKE 'SELECT id, title, premiered_on, source_url, summary,%'""")
    print(mode, 'show SELECTs for ten requests:', reads)
    assert int(reads) == (1 if mode == 'cache' else 10)
    if mode == 'cache':
        container = os.environ['SG_CACHE_ID']

        def redis(*args):
            return subprocess.check_output(['docker', 'exec', container, 'redis-cli', '--raw', *args],
                                           text=True).strip()

        key = 'guardian:v1:show:1'
        assert json.loads(redis('GET', key)) == details
        assert 0 < int(redis('TTL', key)) <= 60
        call('GET', path, reader)
        call('GET', path, locked, expected=403)
        call('GET', 'progress/shows/1', reader)
        assert redis('KEYS', '*') == key
        subprocess.run(['node', 'tests/performance/socket.mjs', 'audit'], check=True,
                       input=json.dumps(dict(tokens=tokens)), text=True)
        redis('SET', key, 'bad-json')
        assert call('GET', 'shows/1') == details
        assert json.loads(redis('GET', key)) == details
        subprocess.run(['docker', 'stop', container], check=True, stdout=subprocess.DEVNULL)
        assert call('GET', 'shows/1') == details
        call('GET', path, locked, expected=403)
        print('Public-only key, expiry, malformed data and outage checks passed.')
elif mode == 'race':
    concurrent_checks()
elif mode in ('socket', 'relay'):
    subprocess.run(['node', 'tests/performance/socket.mjs'], check=True,
                   input=json.dumps(dict(tokens=tokens, accounts=accounts if mode == 'relay' else None)), text=True)
elif mode == 'browser':
    subprocess.run(['node', 'frontend/tests/discussions.browser.cjs'], check=True,
                   input=json.dumps(accounts), text=True)
elif mode == 'baseline':
    baseline()
else:
    raise ValueError(mode)
