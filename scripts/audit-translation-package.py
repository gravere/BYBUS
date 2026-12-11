#!/usr/bin/env python3
"""Read-only whole-package checks. Does not rewrite translations or claim UI acceptance.

python scripts/audit-translation-package.py --translation <LLC_zh-CN> \
    --original <Localize> --font <ChineseFont.ttf> --output <private-report-dir>
Only standard Python libraries are required. Keep reports and game data local.
"""
import argparse
import collections
import hashlib
import json
from pathlib import Path
import re
import struct
import unicodedata


def glyphs(path):
    data = path.read_bytes()
    def u16(pos): return struct.unpack_from('>H', data, pos)[0]
    def u32(pos): return struct.unpack_from('>I', data, pos)[0]
    tables = {data[12+i*16:16+i*16]: u32(20+i*16) for i in range(u16(4))}
    base = tables[b'cmap']
    result = set()
    for i in range(u16(base+2)):
        record = base+4+i*8
        platform, encoding = u16(record), u16(record+2)
        if platform != 0 and (platform, encoding) not in ((3, 1), (3, 10)):
            continue
        start = base + u32(record+4)
        fmt = u16(start)
        if fmt == 12:
            for j in range(u32(start+12)):
                first, last, glyph = struct.unpack_from('>III', data, start+16+j*12)
                result.update(range(first + (glyph == 0), min(last, 0x10ffff)+1))
        elif fmt == 4:
            count = u16(start+6)//2
            ends, starts = start+14, start+16+2*count
            deltas, ranges = starts+2*count, starts+4*count
            for j in range(count):
                first, last, delta, offset = u16(starts+j*2), u16(ends+j*2), u16(deltas+j*2), u16(ranges+j*2)
                for cp in range(first, min(last, 0xfffe)+1):
                    gid = u16(ranges+j*2+offset+2*(cp-first)) if offset else cp
                    if ((gid + delta) & 0xffff) if (gid or not offset) else False:
                        result.add(cp)
    return result


def leaves(value, fields, context='$'):
    if isinstance(value, dict):
        identity = value.get('id', value.get('key'))
        if identity is not None:
            context += '['+str(identity)+']'
        for name, child in value.items():
            if isinstance(child, str) and name in fields:
                yield context+'.'+name, name, child
            elif isinstance(child, (dict, list)):
                yield from leaves(child, fields, context+'.'+name)
    elif isinstance(value, list):
        for i, child in enumerate(value):
            if isinstance(child, (dict, list)):
                # Identified arrays are joined by ID; anonymous arrays use position.
                suffix = '' if isinstance(child, dict) and ('id' in child or 'key' in child) else '['+str(i)+']'
                yield from leaves(child, fields, context+suffix)
            elif isinstance(child, str) and context.rsplit('.', 1)[-1] in ('successDesc', 'failureDesc', 'result'):
                yield context+'['+str(i)+']', context.rsplit('.', 1)[-1], child


def main():
    p = argparse.ArgumentParser(description=__doc__)
    for key in ('translation', 'original', 'font', 'output'):
        p.add_argument('--'+key, type=Path, required=True)
    args = p.parse_args()
    policy = (Path(__file__).resolve().parents[1]/'app/src/main/java/com/example/limbuszhcn/container/TranslationTextPolicy.kt').read_text(encoding='utf-8')
    fields = set(re.findall(r'"(\w+)"', policy.split('val DISPLAY_FIELDS: Set<String> = setOf(', 1)[1].split('\n    )', 1)[0]))
    args.output.mkdir(parents=True, exist_ok=True)
    token = re.compile(r'\[([A-Za-z][A-Za-z0-9_]*)]')
    placeholder = re.compile(r'(?<!\{)\{([0-9]+)(?:,[^{}:]+)?(?::[^{}]+)?\}(?!\})')
    font = glyphs(args.font)
    original_tokens, translated_tokens = set(), collections.defaultdict(list)
    characters, missing_characters = set(), collections.defaultdict(list)
    issues, table_counts, originals = [], collections.Counter(), {}
    for language in ('en', 'jp', 'kr'):
        for f in (args.original/language).rglob('*.json'):
            try:
                document = json.loads(f.read_text(encoding='utf-8-sig'))
                rows = list(leaves(document, fields))
                originals[(language, str(f.relative_to(args.original/language)).replace('\\', '/'))] = rows
                for _, _, text in rows:
                    original_tokens.update(token.findall(text))
            except (ValueError, UnicodeError) as e:
                issues.append(dict(kind='original_parse', file=str(f.relative_to(args.original)), detail=str(e)))
    glossary_ids = set()
    glossary_tables = [f for f in args.translation.rglob('*.json') if re.fullmatch(r'(?:Bufs|BattleKeywords)(?:[-_][A-Za-z0-9_-]+)?\.json', f.name)]
    for file in glossary_tables:
        doc = json.loads(file.read_text(encoding='utf-8-sig'))
        glossary_ids.update(str(r['id']) for r in doc.get('dataList', []) if 'id' in r)
    total = 0
    translated_tables = set()
    for f in sorted(args.translation.rglob('*.json')):
        relative = f.relative_to(args.translation).as_posix()
        if relative.startswith('Info/'):
            table_counts['metadata'] += 1
            continue
        try:
            document = json.loads(f.read_text(encoding='utf-8-sig'))
            rows = list(leaves(document, fields))
        except (ValueError, UnicodeError) as e:
            issues.append(dict(kind='translation_parse', file=relative, detail=str(e)))
            continue
        table_counts['translation'] += 1
        translated_tables.add(relative)
        total += len(rows)
        translated = {key: text for key, _, text in rows}
        if len(translated) != len(rows):
            issues.append(dict(kind='duplicate_display_identity', file=relative, fields=len(rows)-len(translated)))
        for key, field, text in rows:
            for identifier in token.findall(text):
                if len(translated_tokens[identifier]) < 8:
                    translated_tokens[identifier].append(dict(file=relative, field=key))
            if '\ufffd' in text or any(ord(c) < 32 and c not in '\n\r\t' for c in text):
                issues.append(dict(kind='invalid_character', file=relative, field=key))
            visible = re.sub(r'<[^>]*>|\[[A-Za-z][A-Za-z0-9_]*]', '', text)
            for char in set(visible):
                cp = ord(char)
                if char.isspace() or cp < 32 or unicodedata.category(char) == 'Cf':
                    continue
                characters.add(cp)
                if cp not in font and len(missing_characters[cp]) < 5:
                    missing_characters[cp].append(dict(file=relative, field=key))
        for language in ('en', 'jp', 'kr'):
            name = language.upper()+'_'+f.name
            key = str(Path(relative).with_name(name)).replace('\\', '/')
            source = originals.get((language, key))
            if source is None:
                issues.append(dict(kind='missing_original_table', file=relative, language=language))
                continue
            table_counts['paired_'+language] += 1
            for identity, field, original in source:
                target = translated.get(identity)
                if target is None and original:
                    issues.append(dict(kind='missing_display_field', file=relative, language=language, field=identity, display=field))
                elif target is not None and set(placeholder.findall(original)) != set(placeholder.findall(target)):
                    siblings = [text for other in ('en','jp','kr')
                        for ident, _, text in originals.get((other, str(Path(relative).with_name(other.upper()+'_'+f.name)).replace('\\', '/')), [])
                        if ident == identity]
                    matches_sibling = any(set(placeholder.findall(s)) == set(placeholder.findall(target)) for s in siblings)
                    issues.append(dict(kind='original_locale_template_difference' if matches_sibling else 'placeholder_mismatch', file=relative, language=language, field=identity,
                        source=sorted(set(placeholder.findall(original))), target=sorted(set(placeholder.findall(target)))))
    # Installed trees may retain retired files. Report these separately rather
    # than silently assuming every file on disk is in the current manifest.
    for (language, path), source in originals.items():
        plain = str(Path(path).with_name(Path(path).name.removeprefix(language.upper()+'_'))).replace('\\', '/')
        if plain not in translated_tables:
            nonempty = sum(bool(text) for _, _, text in source)
            issues.append(dict(kind='original_without_translation' if nonempty else 'empty_original_without_translation',
                file=plain, language=language, displayFields=nonempty,
                requiresActiveManifest=True))
    for identifier, references in translated_tokens.items():
        if identifier not in glossary_ids and identifier not in original_tokens:
            issues.append(dict(kind='unresolved_token', token=identifier, references=references))
    fonts = [dict(code=f'U+{cp:04X}', char=chr(cp), references=locations) for cp, locations in sorted(missing_characters.items())]
    summary = dict(tables=dict(table_counts), displayFields=total, glossaryTables=len(glossary_tables), glossaryIds=len(glossary_ids),
        originalTokenIds=len(original_tokens), translatedTokenIds=len(translated_tokens),
        issues=dict(collections.Counter(i['kind'] for i in issues)), visibleCodepoints=len(characters),
        absentFromPrimaryFont=len(fonts), fontSha256=hashlib.sha256(args.font.read_bytes()).hexdigest(),
        limits=['Structural/static checks, not a review of translation meaning or all UI layouts.',
                'A glyph absent from the primary font may be rendered by a game fallback.',
                'Missing fields and placeholder differences require classification before changes.'])
    for name, data in (('package-summary.json', summary), ('package-findings.json', issues), ('font-findings.json', fonts)):
        (args.output/name).write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps(summary, ensure_ascii=True, indent=2))


if __name__ == '__main__':
    main()
