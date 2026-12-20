#!/usr/bin/env python3
"""Extract the production particle transaction into a standalone C++17 replay.
Usage: python scripts/native-particle-exact-tests.py path/to/output.cpp
Compile output.cpp with a host C++17 compiler, then run it. No device required.
Pass the optional TSV from LeNoirCompanionWireReplayTest to replay real values
through the production parser and transaction against host-only properties.
"""
from pathlib import Path
import argparse
p = argparse.ArgumentParser()
p.add_argument('output', type=Path)
a = p.parse_args()
root = Path(__file__).resolve().parent.parent
foundation = root / 'third_party/virtualapp-upstream/lib/src/main/jni/Foundation'
source = (foundation / 'LimbusSkinFx.inc').read_text(encoding='utf-8')
visual = (foundation / 'LimbusSkinVisual.inc').read_text(encoding='utf-8')
template = (root / 'scripts/native-particle-exact-tests.cpp.in').read_text(encoding='utf-8-sig')
start = source.index('    struct ExactTransaction {')
end = source.index('    // END EXACT_PROPERTY_TRANSACTION', start)
recipe = source[source.index('    struct Recipe {'):source.index('    struct Spec {')]
split = visual[visual.index('std::vector<std::string> split('):visual.index('Ref keep(void *value)')]
for key in ('__EXACT__', '__RECIPE__', '__SPLIT__'):
    assert template.count(key) == 1
a.output.parent.mkdir(parents=True, exist_ok=True)
a.output.write_text(template.replace('__EXACT__', source[start:end]).replace('__RECIPE__', recipe)
                    .replace('__SPLIT__', split), encoding='utf-8', newline='\n')
