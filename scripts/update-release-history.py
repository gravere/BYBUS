"""Keep small release notes after old binary releases are removed."""
from pathlib import Path
import argparse, json, re, subprocess
from release_notes import update_summary

root = Path(__file__).resolve().parent.parent
parser = argparse.ArgumentParser()
parser.add_argument('--seed-git', action='store_true')
args = parser.parse_args()
path = root/'docs/update-history.json'
versions = {v['versionCode']: v for v in json.loads(path.read_text('utf8'))['versions']} if path.exists() else {}
if args.seed_git:
    tags = subprocess.check_output(['git', 'tag', '-l', 'v*-build.*'], cwd=root, text=True).splitlines()
    for tag in tags:
        match = re.fullmatch(r'(v\d+\.\d+\.\d+)-build\.(\d+)', tag)
        if not match or int(match[2]) in versions:
            continue
        result = subprocess.run(['git', 'show', tag+':docs/release-notes.md'], cwd=root, capture_output=True, encoding='utf8')
        if result.returncode: continue
        try: notes = update_summary(result.stdout)
        except ValueError: continue
        code = int(match[2])
        versions[code] = dict(versionCode=code, versionName=match[1], notes=notes)
gradle = (root/'app/build.gradle.kts').read_text('utf8')
code = int(re.search(r'versionCode\s*=\s*(\d+)', gradle)[1])
name = re.search(r'versionName\s*=\s*"([^"]+)"', gradle)[1]
assert re.fullmatch(r'v\d+\.\d+\.\d+', name), 'Only public stable versions belong in this history'
versions[code] = dict(versionCode=code, versionName=name, notes=update_summary((root/'docs/release-notes.md').read_text('utf8')))
entries = sorted(versions.values(), key=lambda v:v['versionCode'], reverse=True)
assert len(entries) <= 1000 and all(0 < len(v['notes']) <= 3000 for v in entries)
data = json.dumps(dict(schema=1, versions=entries), ensure_ascii=False, indent=2)+'\n'
assert len(data.encode('utf8')) <= 512*1024
path.write_text(data, 'utf8')
print(f"Saved {len(entries)} version notes, codes {entries[-1]['versionCode']}..{code}")
