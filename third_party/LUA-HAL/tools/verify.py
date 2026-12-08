# SPDX-License-Identifier: MIT
"""Build and verify one configuration, failing on the first failed command."""
from pathlib import Path
import re
import subprocess
import sys
import argparse
import json
import shlex

root = Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser()
parser.add_argument('build',nargs='?',default='build-o2')
parser.add_argument('config',nargs='?',default='Release')
parser.add_argument('--optimization',choices=('2','3'),default='2')
args=parser.parse_args()
build = root / args.build
config = args.config

def run(*args):
    subprocess.run(args, cwd=root, check=True)

for folder in ('Source', 'Include'):
    for file in (root / folder).glob('*'):
        if file.suffix not in ('.c', '.h'):
            continue
        if re.search(r'\b(?:_?setjmp|_?longjmp|jmp_buf|lua_longjmp)\b', file.read_text()):
            raise SystemExit(f'Forbidden jump primitive in {file}')

configure=['cmake', '-S', str(root), '-B', str(build), '-G', 'Ninja', '-DCMAKE_BUILD_TYPE=' + config,
           '-DBUILD_TESTING=ON', '-DLUA_BUILD_TOOLS=ON', '-DCMAKE_EXPORT_COMPILE_COMMANDS=ON']
if config=='Release':
    configure.append('-DCMAKE_C_FLAGS_RELEASE=-O'+args.optimization+' -DNDEBUG')
run(*configure)
# Check the actual commands for every runtime, CLI, example and test source.
commands = json.loads((build / 'compile_commands.json').read_text())
if not commands:
    raise SystemExit('No C compilation commands were generated')
for entry in commands:
    flags = entry.get('arguments') or shlex.split(entry['command'].replace('\\', '/'))
    if Path(entry['file']).suffix != '.c' or '-std=c99' not in flags:
        raise SystemExit(f'Expected pure C99 compilation: {entry}')
    if config == 'Release':
        optimization = [flag for flag in flags if re.fullmatch(r'-O(?:[0-3sgz]|fast)', flag)]
        if not optimization or optimization[-1] != '-O' + args.optimization:
            raise SystemExit(f'Unexpected optimization flags: {entry}')
run('cmake', '--build', str(build), '-j', '6')
run('ctest', '--test-dir', str(build), '--output-on-failure', '--no-tests=error')
symbols = subprocess.check_output(['nm', '--undefined-only', str(build / 'liblua_mcu.a')], text=True)
if re.search(r'(?:setjmp|longjmp|__cxa_throw|_Unwind_)', symbols):
    raise SystemExit('Unexpected jump / exception dependency in runtime archive')
run(sys.executable, str(root / 'tools' / 'run_official.py'), str(build))
print('Verified pure C99 commands, optimization, source scan, archive symbols, native tests and official basic suite.')
