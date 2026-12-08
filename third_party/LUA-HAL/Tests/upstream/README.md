# Lua 5.5.1 basic tests

These Lua scripts come from the official Lua 5.5.1 test suite:
[Lua test suites](https://www.lua.org/tests/).

Only the Lua scripts used by the portable basic test mode are retained.
The original runtime, native testC module and optional native test libraries
are not bundled. Local C API tests in the parent directory cover this
project's status-returning ABI.

Archive: `lua-5.5.1-tests.tar.gz`  
SHA-256: `da07b543872dc0bb2ff12aabd0c248578d78df3eb6b67efdc537a46d455c7f31`

Run with `python tools/run_official.py <build-directory>`. The runner copies
these scripts to the build directory, enables `_U=true`, and on Windows skips
the Linux `/dev/null` and `/dev/full` device block in the copy. The checked-in
Lua scripts retain their upstream contents. See LICENSE for the MIT license.
