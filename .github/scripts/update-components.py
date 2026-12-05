#!/usr/bin/env python3
"""Refresh one component's dependency lock to current public main revisions."""
import json
from pathlib import Path
import re
import subprocess
import sys

path=Path(sys.argv[1])/'.github/components.json'
lock=json.loads(path.read_text())
for name in lock:
    if not re.fullmatch(r'pocket-office-[a-z]+',name):raise SystemExit('Unexpected component name')
    row=subprocess.check_output(['git','ls-remote',f'https://github.com/tader/{name}.git','refs/heads/main'],text=True).split()
    if len(row)!=2 or not re.fullmatch(r'[0-9a-f]{40}',row[0]):raise SystemExit('Missing main revision')
    lock[name]=row[0]
path.write_text(json.dumps(lock,indent=2,sort_keys=True)+'\n')
print('Updated dependency pins; review the diff, run CI, and commit the lock file.')
