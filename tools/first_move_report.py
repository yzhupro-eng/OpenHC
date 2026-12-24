"""Analyze first-move timing for a single process. Missing stages stay missing."""
import re
import statistics
import sys
from collections import Counter


def parse(lines):
    rows = {}
    pids = set()
    for line in lines:
        m = re.search(r'OpenHC-FirstMove.*?id=(\d+) (render|timeout|superseded) (.*)', line)
        if not m:
            continue
        pid = re.search(r'\d\d:\d\d:\d\d\.\d+\s+(\d+)\s+\d+\s+', line)
        if pid:
            pids.add(pid[1])
        if len(pids) > 1:
            raise ValueError('Multiple app processes. Filter to one run first.')
        key = int(m[1])
        row = {k: int(v) for k, v in re.findall(r'(\w+)=(-?\d+)', m[3])}
        if 'heldMs' not in row:
            raise ValueError(f'Missing heldMs for id {key}')
        costs = [row.get(k, -1) for k in ('mapUs', 'waitUs', 'taskToWriteUs')]
        if min(costs) >= 0:
            row['entryToWriteUs'] = sum(costs)
            if row.get('dispatchMs', -1) >= 0:
                row['sampleToWriteUs'] = row['dispatchMs'] * 1000 + sum(costs)
        if key in rows and rows[key] != (m[2], row):
            raise ValueError(f'Conflicting samples for id {key}')
        rows[key] = (m[2], row)
    return rows


def summarize(rows):
    print('samples', len(rows), dict(Counter(s for s, _ in rows.values())))
    print('dispatchMs = selected MOVE sample age at mapper entry, including history')
    for label, accept in [('firstMove<350ms', lambda t: 0 <= t < 350),
                          ('firstMove>=700ms', lambda t: t >= 700),
                          ('other', lambda t: t < 0 or 350 <= t < 700)]:
        data = [r for _, r in rows.values() if accept(r['heldMs'])]
        print(label, len(data))
        if not data:
            continue
        for key in ('heldMs', 'distancePx', 'history', 'skipped', 'dispatchMs', 'mapUs',
                    'waitUs', 'taskToWriteUs', 'writeUs', 'entryToWriteUs', 'sampleToWriteUs',
                    'nextVideoUs', 'feedUs', 'decodeUs', 'renderUs', 'appUs'):
            x = [r[key] / (1000 if key.endswith('Us') else 1)
                 for r in data if r.get(key, -1) >= 0]
            name = key[:-2] + 'Ms' if key.endswith('Us') else key
            print(name, 'n', len(x), 'missing', len(data) - len(x),
                  'median', round(statistics.median(x), 3) if x else 'NA',
                  'max', round(max(x), 3) if x else 'NA')


if __name__ == '__main__':
    summarize(parse(sys.stdin))
