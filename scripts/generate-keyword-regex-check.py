"""Generate a read-only app_process check against Android's real regex engine.

Compile the generated Java with javac/D8, then execute the dex on an authorized
device. Desktop JVM tests do not establish Android ICU pattern compatibility.
Only complete literal Regex arguments are collected; dynamic expressions are
covered by the normal keyword regression tests.
"""
import argparse
import base64
import json
import re
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument('--output', required=True, type=Path)
args = parser.parse_args()
root = Path(__file__).resolve().parent.parent
names = ('SourceKeywordLinks', 'LiveKeywordSources', 'StatusLinkConservation',
         'KeywordModelScope', 'SkillRichKeywordEvidence', 'LiveTranslationStore',
         'LegacyKeywordMarkup', 'TranslationJsonPairer')
literal = re.compile(r'Regex\(\s*(?:"""(.*?)"""|"((?:\\.|[^"\\])*)")\s*(?=[,)])', re.S)
rows = []
for name in names:
    source = root / 'app/src/main/java/com/example/limbuszhcn/container' / (name + '.kt')
    text = source.read_text('utf8')
    for match in literal.finditer(text):
        value = match[1] if match[1] is not None else json.loads('"' + match[2] + '"')
        if re.search(r'(?<!\\)\$(?:[A-Za-z_]|\{)', value):
            continue
        label = name + ':' + str(text.count('\n', 0, match.start()) + 1)
        # These Java script aliases compiled on desktop/newer test devices but
        # crashed class initialization on a reporter's Android ICU. Stop even if
        # the currently attached device happens to accept them. The production
        # linkers use code-point UnicodeScript checks instead of regex aliases.
        if re.search(r'\\[pP]\{Is(?:Han|Hangul|Hiragana|Katakana)\}', value):
            raise SystemExit(label + ': Android-incompatible script regex alias')
        rows.append((label, base64.b64encode(value.encode()).decode()))
assert len(rows) >= 20, 'Regex extraction unexpectedly incomplete'
entries = ',\n'.join('{' + json.dumps(label) + ',' + json.dumps(value) + '}' for label, value in rows)
java = '''import java.util.Base64;
import java.util.regex.Pattern;
public final class KeywordRegexCheck {
  public static void main(String[] args) {
    String sdk = "not-android";
    try { sdk = String.valueOf(Class.forName("android.os.Build$VERSION").getField("SDK_INT").get(null)); }
    catch (ReflectiveOperationException ignored) { }
    System.out.println("Runtime: " + System.getProperty("java.vm.name") + "; Android SDK: " + sdk);
    String[][] rows = { ENTRIES };
    int failed = 0;
    for (String[] row : rows) {
      try { Pattern.compile(new String(Base64.getDecoder().decode(row[1]), java.nio.charset.StandardCharsets.UTF_8)); }
      catch (RuntimeException error) { failed++; System.out.println(row[0] + " " + error); }
    }
    System.out.println("Keyword regex: " + rows.length + " checked, " + failed + " failed");
    if (failed != 0) throw new AssertionError("Android regex compatibility failed");
  }
}
'''.replace('ENTRIES', entries)
args.output.mkdir(parents=True, exist_ok=True)
(args.output / 'KeywordRegexCheck.java').write_text(java, 'utf8')
print(f'Generated Android check for {len(rows)} production regex literals')
