# SPDX-License-Identifier: MIT
"""Run the pinned official suite in an isolated working directory.

The only Windows adjustment skips the Linux /dev/null + /dev/full block;
the upstream suite's _port flag does not guard that block in 5.5.1.
"""
from pathlib import Path
import os
import shutil
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
build = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else root / 'build'
source = root / 'Tests' / 'upstream'
work = build / 'official-tests'
work.mkdir(parents=True, exist_ok=True)
shutil.copytree(source, work, dirs_exist_ok=True)
if os.name == 'nt':
    p = work / 'files.lua'
    s = p.read_text()
    old = 'do print("testing flush")'
    assert s.count(old) == 1
    p.write_text(s.replace(old, 'if not _port then print("testing flush")'))
exe = Path(sys.argv[2]).resolve() if len(sys.argv)>2 else build / ('lua.exe' if os.name == 'nt' else 'lua')
result = subprocess.run([str(exe), '-e', '_U=true', 'all.lua'], cwd=work,
                        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=120)
logname = 'official-tests.log' if exe.stem == 'lua' else 'official-tests-' + exe.stem + '.log'
(build / logname).write_bytes(result.stdout)
print(result.stdout.decode(errors='replace')[-5500:])
if result.returncode or b'final OK !!!' not in result.stdout:
    sys.exit(1)
