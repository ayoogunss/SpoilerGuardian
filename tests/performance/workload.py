"""Called after local.sh checks the disposable database and seeds the four base accounts."""
from concurrent.futures import ThreadPoolExecutor
import json
import os
from pathlib import Path
import subprocess
import time


def measure(mode, sql, call, password):
    def login(i):
        credentials = {'email': f'vu{i}@example.org', 'password': password}
        return call('POST', 'auth/login', body=credentials)['accessToken']

    tokens = []
    if mode == 'feed':
        # Reuse only the random fixture password hash. Each VU has a distinct real session.
        sql("""
        INSERT INTO users(username,email,password_hash)
        SELECT 'vu'||i,'vu'||i||'@example.org',password_hash
        FROM users CROSS JOIN generate_series(1,500) i WHERE username='Reader';
        INSERT INTO watched_episodes SELECT u.id,e.id,now() FROM users u CROSS JOIN episodes e
        WHERE u.username LIKE 'vu%' AND (u.username NOT LIKE '%0' OR e.id<>5);
        ANALYZE;
        """)
        with ThreadPoolExecutor(max_workers=8) as pool:
            tokens = list(pool.map(login, range(1, 501)))
        assert len(set(tokens)) == 500
    work = Path(os.environ['SG_WORK'])
    (work / 'sessions.json').write_text(json.dumps(tokens))

    def run(users, seconds):
        env = dict(PATH=os.environ['PATH'], HOME=os.environ['HOME'], SG_WORK=str(work),
                   PROFILE=mode, USERS=str(users), SECONDS_PER_RUN=str(seconds))
        sql('SELECT pg_stat_statements_reset()')
        start = time.perf_counter()
        process = subprocess.run(['k6', 'run', '--quiet', '--no-usage-report', 'tests/performance/load.js'],
                                 env=env, stdout=subprocess.PIPE, text=True, timeout=seconds + 60)
        elapsed = time.perf_counter() - start
        result = json.loads(process.stdout)
        result['wallSeconds'] = round(elapsed, 4)
        result['readsPerSecond'] = round(result['reads'] / elapsed, 2)
        if mode != 'feed':
            result['showSelects'] = int(sql("""SELECT coalesce(sum(calls),0) FROM pg_stat_statements
                WHERE userid='guardian_app'::regrole AND query LIKE 'SELECT id, title, premiered_on,%'"""))
        print(json.dumps(result), flush=True)
        process.check_returncode()
        assert result['started'] == users and result['reads'] > 0
        assert result['requests'] == result['reads'] + result['denials']
        assert result['errors'] == result['unexpectedContent'] == 0
        if mode == 'feed':
            assert result['denials'] > 0
        elif mode == 'public':
            assert result['showSelects'] == result['reads']
        else:
            assert result['showSelects'] < result['reads']

    if mode == 'feed':
        run(50, 10)
        run(200, 10)
        for _ in range(3):
            run(500, 20)
    else:
        run(100, 10)
        for _ in range(3):
            run(100, 15)
