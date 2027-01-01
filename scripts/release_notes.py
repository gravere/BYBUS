"""Render release prose from APK metadata; keep version numbers out of maintained docs."""
import re

from release_metrics import decorate

RELEASE_CATEGORIES = ("新增", "修复", "优化", "更新")
MAX_CHANGES = 8
MAX_CHANGE_LENGTH = 42


def section(source: str, title: str) -> str:
    headings = list(re.finditer(r'^## (.+?)\s*$', source, re.MULTILINE))
    matches = [i for i, heading in enumerate(headings) if heading[1] == title]
    if len(matches) != 1:
        raise ValueError(f'Expected one release notes section: {title}')
    index = matches[0]
    end = headings[index + 1].start() if index + 1 < len(headings) else len(source)
    content = source[headings[index].end():end].strip()
    if not content:
        raise ValueError(f'Empty release notes section: {title}')
    return content


def update_summary(source: str) -> str:
    lines = [line.strip() for line in section(source, '更新内容').splitlines() if line.strip()]
    if any(not line.startswith('- ') or not line[2:].strip() for line in lines):
        raise ValueError('Write each user-facing change as a bullet')
    return '\n'.join(lines)


def public_release_sections(source: str) -> str:
    """Require short, explicit categories for new releases, not archived notes."""
    groups = {name: [] for name in RELEASE_CATEGORIES}
    changes = update_summary(source).splitlines()
    if len(changes) > MAX_CHANGES:
        raise ValueError(f'Keep at most {MAX_CHANGES} user-facing changes')
    for line in changes:
        match = re.fullmatch(r'- \[([^\[\]]+)\] (\S.*)', line)
        if not match or match[1] not in groups:
            raise ValueError('Start each change with [新增], [修复], [优化] or [更新]')
        category, body = match.groups()
        if len(body) > MAX_CHANGE_LENGTH:
            raise ValueError(f'Keep each change to {MAX_CHANGE_LENGTH} characters')
        groups[category].append(body)
    return '\n\n'.join(
        f"## {category}\n\n" + '\n'.join(f'- {body}' for body in bodies)
        for category, bodies in groups.items() if bodies
    )


def render_release_notes(manifest: dict, source: str) -> str:
    version, code = manifest['versionName'], manifest['versionCode']
    if not re.fullmatch(r'v\d+(?:\.\d+){1,2}', version) or type(code) is not int or code <= 0:
        raise ValueError('Invalid APK release version')
    apk = 'BYBUS-Android.apk'
    tag = f'{version}-build.{code}'
    url = f'https://github.com/gravere/BYBUS/releases/download/{tag}/{apk}'
    for delta in manifest.get('deltas', []):
        previous = delta['fromVersionCode']
        if type(previous) is not int or not 0 < previous < code:
            raise ValueError('Invalid delta base version')
        expected = f'BYBUS-update-{previous}-to-{code}.delta'
        if delta['name'] != expected:
            raise ValueError('Delta filename does not match APK versions')
    return decorate(f"{public_release_sections(source)}\n\n[下载完整安装包]({url})", tag) + "\n"
