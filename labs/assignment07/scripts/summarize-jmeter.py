"""Validate the responses.xml written by JMeter and save summary.json; never synthesizes results."""
import collections
from datetime import datetime, timezone, timedelta
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

root = Path(sys.argv[1]).resolve()
samples = list(ET.parse(root / 'responses.xml').getroot())
burst = [sample for sample in samples if sample.get('lb') == 'Book detail burst']
counts = collections.Counter(sample.get('rc') for sample in burst)
assert len(burst) == 100 and counts['200'] > 0 and counts['429'] > 0, counts
assert set(counts) == {'200', '429'}, counts

# Rounds are released together by a Synchronizing Timer and paused 1 s apart: split on time gaps.
rounds, current, previous = [], [], None
for sample in sorted(burst, key=lambda s: int(s.get('ts'))):
    if previous is not None and int(sample.get('ts')) - previous > 500:
        rounds.append(current)
        current = []
    current.append(sample)
    previous = int(sample.get('ts'))
rounds.append(current)
per_round = [sum(s.get('rc') == '200' for s in group) for group in rounds]
assert len(rounds) == 5 and all(len(group) == 20 for group in rounds), [len(group) for group in rounds]
assert all(1 <= passed <= 5 for passed in per_round), per_round

recovery = [sample.get('rc') for sample in samples if sample.get('lb') == 'Recovery detail']
assert recovery == ['200'], recovery

limited = next(sample for sample in burst if sample.get('rc') == '429')
headers = limited.findtext('responseHeader')
body = json.loads(limited.findtext('responseData'))
assert body['code'] == 'RATE_LIMITED' and 'Retry-After: 1' in headers, (headers, body)

started = min(int(sample.get('ts')) for sample in burst)
summary = {
    'tool': 'Apache JMeter 5.6.3',
    'executedAt': datetime.fromtimestamp(started / 1000, timezone(timedelta(hours=8))).isoformat(),
    'threads': 20, 'loops': 5, 'requests': len(burst),
    'counts': dict(sorted(counts.items())),
    'http200PerRound': per_round,
    'recoveryStatus': int(recovery[0]),
    'sample429': {'headers': headers, 'body': body},
}
(root / 'summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
print(json.dumps(summary, ensure_ascii=False, indent=2))
