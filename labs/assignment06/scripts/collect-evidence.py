"""Extract transaction evidence, not full DEBUG logs or environment/configuration values."""
import argparse
from pathlib import Path
import re

parser = argparse.ArgumentParser()
parser.add_argument('--order-log', type=Path, required=True)
parser.add_argument('--inventory-log', type=Path, required=True)
parser.add_argument('--seata-log', type=Path, required=True)
args = parser.parse_args()
out = Path(__file__).resolve().parents[1] / 'docs/evidence'
out.mkdir(parents=True, exist_ok=True)
patterns = {
    'order': r'GLOBAL_BEGIN|INJECT_ORDER_FAILURE|GLOBAL_ORDER_REJECTED|SimulatedOrderFailureException|rollback status:|commit status:|queueId=.*-> (SUCCEEDED|FAILED)|duplicate delivery skipped',
    'inventory': r'INVENTORY_BRANCH_COMMITTED|Branch Rollback|BranchRollback|branch rollback|undo.*(success|delete)|UndoLogManager.*(undo|Undo)',
    'seata': r'Server started, service listen port|Begin new global transaction|Register branch successfully|Rollback.*(success|Success)|Commit.*(success|Success)|globalStatus=|branchStatus=',
}
for name, path in [('order', args.order_log), ('inventory', args.inventory_log), ('seata', args.seata_log)]:
    lines = path.read_text(encoding='utf-8-sig', errors='replace').splitlines()
    selected = [line for line in lines if re.search(patterns[name], line)]
    if not selected: raise SystemExit('No evidence found in ' + str(path))
    (out / (name + '-console.txt')).write_text('\n'.join(selected) + '\n', encoding='utf-8')
    print(name, len(selected), 'evidence lines')
