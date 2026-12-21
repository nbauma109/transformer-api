#!/usr/bin/env python3
"""Differential JD audit: independent JVMs, reproducible corpus, resumable raw evidence."""
import argparse
import concurrent.futures
import csv
import difflib
import hashlib
import html
import json
import math
import os
from pathlib import Path
import re
import statistics
import subprocess
import threading
import zipfile

ROOT = Path(__file__).resolve().parent
CENTRAL = 'https://repo.maven.apache.org/maven2'
LOCKS = {}
LOCKS_GUARD = threading.Lock()
# Consume strings/text blocks before comments; keep operators and literal spellings distinct.
TOKEN = re.compile(r'''(?P<space>\s+)|(?P<comment>//[^\r\n]*|/\*[\s\S]*?(?:\*/|\Z))|(?P<literal>"""(?:\\[\s\S]|(?!""")[\s\S])*?(?:"""|\Z)|"(?:\\[\s\S]|[^"\\])*"|'(?:\\[\s\S]|[^'\\])*')|(?:0[xX][0-9a-fA-F_]+(?:\.[0-9a-fA-F_]*)?(?:[pP][+-]?[0-9_]+)?[fFdDlL]?|0[bB][01_]+[lL]?|(?:[0-9][0-9_]*(?:\.[0-9_]*)?|\.[0-9][0-9_]*)(?:[eE][+-]?[0-9_]+)?[fFdDlL]?)|(?:[^\W\d]|[$])(?:\w|[$])*|>>>=|>>>|>>=|<<=|==|!=|<=|>=|\+\+|--|&&|\|\||->|::|\+=|-=|\*=|/=|%=|&=|\|=|\^=|<<|>>|\.\.\.|[^\s]''', re.VERBOSE)


def tokens(source):
    result = [m.group() for m in TOKEN.finditer(source) if m.lastgroup not in ('space', 'comment')]
    # Imports are printer-dependent; retain package, body and all literals.
    start = 0
    if result and result[0] == 'package' and ';' in result:
        start = result.index(';') + 1
    end = start
    while end < len(result) and result[end] == 'import':
        try:
            end = result.index(';', end) + 1
        except ValueError:
            break
    return result[:start] + result[end:]


def diagnostics(source, engine):
    # Match the actual printers' fallback markers; do not mistake quoted Java strings for comments.
    if engine == 'v0':
        return any(re.match(r'//\s*Byte code:', m.group()) for m in TOKEN.finditer(source)
                   if m.lastgroup == 'comment')
    return bool(re.search(r'^\s*assert false\s*:\s*"Decompilation failed at line #[0-9]+ -> offsets \[',
                          source, flags=re.MULTILINE))


def difference(a, b):
    """Exact LCS via bit-parallel DP, O(len(a)*len(b)) bit operations."""
    if len(a) < len(b):
        a, b = b, a
    masks = {}
    for i, t in enumerate(b):
        masks[t] = masks.get(t, 0) | (1 << i)
    row = 0
    for t in a:
        x = row | masks.get(t, 0)
        row = x & ~(x - ((row << 1) | 1))
    edits = len(a) + len(b) - 2 * row.bit_count()
    return edits, 100 * edits / (len(a) + len(b)) if a or b else 0.0


def sha(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def fetch(coord, cache):
    group, artifact, version = coord.split(':')
    if not all(re.fullmatch(r'[A-Za-z0-9_.-]+', x) and x not in ('.', '..') for x in (group, artifact, version)):
        raise ValueError(f'Invalid Maven coordinate: {coord}')
    path = cache / (coord.replace(':', '_') + '.jar')
    if path.exists() and zipfile.is_zipfile(path):
        return path
    url = f'{CENTRAL}/{group.replace(".", "/")}/{artifact}/{version}/{artifact}-{version}.jar'
    tmp = path.with_suffix('.part')
    subprocess.run(['curl', '--fail', '--silent', '--show-error', '--location', '--retry', '2',
                    '--max-time', '120', url, '-o', str(tmp)], check=True)
    if not zipfile.is_zipfile(tmp):
        raise ValueError(f'Not a valid JAR: {coord}')
    tmp.replace(path)
    return path


def classes(jar, include_nested, excluded=None):
    with zipfile.ZipFile(jar) as archive:
        names = {n[:-6] for n in archive.namelist() if n.endswith('.class')
                 and not n.startswith('META-INF/') and n.rsplit('/', 1)[-1] != 'module-info.class'}
        for name in sorted(names):
            # Skip likely nested classes whose enclosing class is present; engines render them in the outer source.
            if not include_nested and '$' in name.rsplit('/', 1)[-1]:
                package, _, simple = name.rpartition('/')
                outer = simple.split('$')[0]
                if (package + '/' if package else '') + outer in names:
                    continue
            data = archive.read(name + '.class')
            source = class_source_file(data)
            if not java_source_file(source):
                if excluded is not None:
                    excluded.append(dict(class_name=name, source_file=source or '',
                                         reason='non-java-source' if source else 'unknown-source'))
                continue
            yield name, int.from_bytes(data[6:8], 'big'), hashlib.sha256(data).hexdigest()


def constant_pool(data):
    """Return the constant-pool end offset and UTF-8 entries, or None for malformed data."""
    if len(data) < 10 or data[:4] != b'\xca\xfe\xba\xbe':
        return None
    count = int.from_bytes(data[8:10], 'big')
    index, pos = 1, 10
    utf8 = {}
    sizes = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4,
             12: 4, 15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}
    while index < count and pos < len(data):
        tag = data[pos]
        pos += 1
        if tag == 1:
            if pos + 2 > len(data):
                return None
            length = int.from_bytes(data[pos:pos+2], 'big')
            pos += 2
            if pos + length > len(data):
                return None
            utf8[index] = data[pos:pos+length]
            pos += length
        elif tag in sizes:
            pos += sizes[tag]
            if tag in (5, 6):
                index += 1
        else:
            return None
        index += 1
    return (pos, utf8) if index == count and pos+2 <= len(data) else None


def class_access_flags(data):
    pool = constant_pool(data)
    return int.from_bytes(data[pool[0]:pool[0]+2], 'big') if pool else None


def class_source_file(data):
    """Read the class-level SourceFile attribute (not a filename guessed from the class name)."""
    pool = constant_pool(data)
    if pool is None:
        return None
    pos, utf8 = pool

    def read(size):
        nonlocal pos
        if pos + size > len(data):
            raise ValueError('truncated classfile')
        value = int.from_bytes(data[pos:pos+size], 'big')
        pos += size
        return value

    def skip(size):
        nonlocal pos
        if pos + size > len(data):
            raise ValueError('truncated classfile')
        pos += size

    def skip_attributes():
        for _ in range(read(2)):
            skip(2)
            skip(read(4))

    try:
        skip(6)  # access_flags, this_class, super_class
        skip(2 * read(2))  # interfaces
        for _ in range(2):  # fields, methods
            for _ in range(read(2)):
                skip(6)
                skip_attributes()
        for _ in range(read(2)):
            name = utf8.get(read(2))
            length = read(4)
            if name == b'SourceFile':
                if length != 2:
                    return None
                filename = utf8.get(read(2))
                return filename.decode('utf-8', errors='replace') if filename else None
            skip(length)
    except ValueError:
        pass
    return None


def java_source_file(source):
    # Positive evidence only. Do not silently include stripped or unknown-source classes.
    return bool(source and source.endswith('.java') and len(source) > len('.java'))


def classpath(engine):
    directory = ROOT / 'target' / engine
    jars = sorted((directory / 'dependency').glob('*.jar'))
    if not jars or not (directory / 'classes' / 'audit' / 'Worker.class').is_file():
        raise ValueError(f'Build {engine} first: mvn -f audit/pom.xml -P{engine} package')
    return os.pathsep.join(map(str, [directory / 'classes', *jars])), jars


def fingerprint():
    manifest = {}
    for engine in ('v0', 'v1'):
        _, jars = classpath(engine)
        manifest[engine] = {p.name: sha(p) for p in jars}
        manifest[engine].update({p.name: sha(p) for p in sorted((ROOT / 'target' / engine / 'classes' / 'audit').glob('*.class'))})
    manifest['java'] = subprocess.check_output(['java', '-version'], stderr=subprocess.STDOUT, text=True).strip()
    return manifest


def run_engine(engine, jar, directory, selection, timeout, heap):
    dest = directory / engine
    dest.mkdir(exist_ok=True)
    cp, _ = classpath(engine)
    with (directory / (engine + '.log')).open('a') as log:
        try:
            result = subprocess.run(['java', f'-Xmx{heap}', '-cp', cp, 'audit.Worker', engine.upper(),
                                     str(jar.resolve()), str(selection), str(dest)], stdout=log, stderr=log,
                                    timeout=timeout, check=False)
            return 'incomplete' if result.returncode == 0 else f'exit:{result.returncode}'
        except subprocess.TimeoutExpired:
            return 'timeout'


def scan(label, jar, output, manifest, args, excluded=None):
    jar_hash = sha(jar)
    omitted = []
    selection = list(classes(jar, args.include_nested, omitted))
    if excluded is not None:
        excluded.extend(dict(jar=label, **row) for row in omitted)
    if not selection:
        print(f'{label}: no confirmed Java source units ({len(omitted)} excluded)', flush=True)
        return []
    if args.limit_classes:
        selection = selection[:args.limit_classes]
    key = hashlib.sha256(json.dumps([jar_hash, selection, manifest], sort_keys=True).encode()).hexdigest()
    directory = output / 'evidence' / key
    with LOCKS_GUARD:
        lock = LOCKS.setdefault(key, threading.Lock())
    with lock:
        return scan_cached(label, jar, jar_hash, directory, selection, output, args)


def scan_cached(label, jar, jar_hash, directory, selection, output, args):
    directory.mkdir(parents=True, exist_ok=True)
    selection_file = directory / 'classes.txt'
    selection_file.write_text(''.join(n + '\n' for n, _, _ in selection), encoding='utf-8')
    outcomes = {}
    for engine in ('v0', 'v1'):
        outcomes[engine] = run_engine(engine, jar, directory, selection_file, args.timeout, args.heap)
    rows = []
    with zipfile.ZipFile(jar) as archive:
        metadata = {}
        for name, _, _ in selection:
            data = archive.read(name + '.class')
            metadata[name] = (class_access_flags(data), class_source_file(data))
    for i, (name, major, digest) in enumerate(selection):
        access, source_file = metadata[name]
        kind = 'package-metadata' if name.rsplit('/', 1)[-1] == 'package-info' else ('unknown' if access is None else 'synthetic' if access & 0x1000 else 'code')
        row = dict(jar=label, jar_sha256=jar_hash, class_name=name, class_sha256=digest, major=major, class_kind=kind, source_file=source_file)
        inputs = {}
        for engine in ('v0', 'v1'):
            source = directory / engine / f'{i}.java'
            error = source.with_suffix('.error')
            status = 'ok' if source.exists() else 'error' if error.exists() else outcomes[engine]
            row[engine + '_status'] = status
            row[engine + '_path'] = str((source if status == 'ok' else error).relative_to(output)) if status in ('ok', 'error') else ''
            if status == 'ok':
                raw = source.read_text(encoding='utf-8')
                inputs[engine] = tokens(raw)
                row[engine + '_diagnostic'] = diagnostics(raw, engine)
                row[engine + '_encoding_warning'] = source.with_suffix('.encoding-warning').exists()
        if len(inputs) == 2 and all(inputs.values()):
            a, b = inputs.values()
            row.update(v0_tokens=len(a), v1_tokens=len(b))
            if max(len(a), len(b)) <= args.max_tokens:
                edits, percent = difference(a, b)
                row.update(edits=edits, diff_percent=percent, status='compared')
            else:
                row['status'] = 'too_large'
        else:
            row['status'] = 'empty_tokens' if len(inputs) == 2 else 'decompilation_failure'
        rows.append(row)
    print(f'{label}: {len(rows)} classes, {sum(r["status"] == "compared" for r in rows)} compared', flush=True)
    return rows


def percentile(values, p):
    return sorted(values)[max(0, math.ceil(len(values) * p) - 1)] if values else None


def size_bucket(row):
    n = max(row['v0_tokens'], row['v1_tokens'])
    return 'small' if n < 100 else 'medium' if n < 1000 else 'large' if n < 10000 else 'huge'


def rank(rows):
    unique = {}
    groups = {}
    size_groups = {}
    for row in rows:
        if row['status'] != 'compared':
            continue
        # Package metadata and compiler-generated synthetic classes are reported but do not
        # distort the executable source baseline (one engine may intentionally omit them).
        kind = row.get('class_kind', 'package-metadata' if row['class_name'].rsplit('/', 1)[-1] == 'package-info' else 'code')
        if kind in ('package-metadata', 'synthetic'):
            row['baseline'] = kind
            continue
        key = (row['class_sha256'], row['v0_tokens'], row['v1_tokens'], row['edits'])
        row['duplicate'] = key in unique
        if not row['duplicate']:
            unique[key] = row
            size = size_bucket(row)
            groups.setdefault((row['major'], size), []).append(row['diff_percent'])
            size_groups.setdefault(size, []).append(row['diff_percent'])
    scores = [r['diff_percent'] for r in unique.values()]
    group_thresholds = {key: percentile(values, .99) for key, values in groups.items() if len(values) >= 100}
    size_thresholds = {key: percentile(values, .99) for key, values in size_groups.items() if len(values) >= 100}
    global_threshold = percentile(scores, .99)
    for row in rows:
        if row['status'] != 'compared' or row.get('baseline') in ('package-metadata', 'synthetic'):
            row['outlier'] = False
            continue
        size = size_bucket(row)
        group_key = (row['major'], size)
        if group_key in group_thresholds:
            threshold, label = group_thresholds[group_key], 'major+size'
        elif size in size_thresholds:
            threshold, label = size_thresholds[size], 'size'
        else:
            threshold, label = global_threshold, 'global'
        row['threshold'] = threshold
        row['baseline'] = label
        row['outlier'] = not row['duplicate'] and row['diff_percent'] >= threshold and row['diff_percent'] > 0
    return scores


FIELDS = ['jar', 'class_name', 'source_file', 'class_kind', 'major', 'class_sha256', 'jar_sha256', 'status', 'v0_status', 'v1_status',
          'v0_diagnostic', 'v1_diagnostic', 'v0_encoding_warning', 'v1_encoding_warning', 'v0_tokens', 'v1_tokens', 'edits', 'diff_percent', 'baseline', 'threshold', 'outlier', 'duplicate',
          'v0_path', 'v1_path', 'diff_path']


def write_csv(path, rows, fields):
    with path.open('w', encoding='utf-8', newline='') as f:
        writer = csv.DictWriter(f, fieldnames=fields, extrasaction='ignore')
        writer.writeheader()
        writer.writerows(rows)


def report(rows, errors, output, manifest, excluded=()):
    rows.sort(key=lambda r: (r['jar'], r['class_name']))
    scores = rank(rows)
    rows.sort(key=lambda r: (r['status'] == 'compared', not r.get('outlier', False), -r.get('diff_percent', 0)))
    for row in rows:
        if not (row.get('outlier') or row.get('v0_diagnostic') or row.get('v1_diagnostic')) or row['v0_status'] != 'ok' or row['v1_status'] != 'ok':
            continue
        a, b = [output / row[e + '_path'] for e in ('v0', 'v1')]
        path = a.parent.parent / (a.stem + '.diff')
        path.write_text(''.join(difflib.unified_diff(a.read_text(encoding='utf-8').splitlines(keepends=True),
                            b.read_text(encoding='utf-8').splitlines(keepends=True), 'v0', 'v1')), encoding='utf-8')
        row['diff_path'] = str(path.relative_to(output))
    write_csv(output / 'classes.csv', rows, FIELDS)
    write_csv(output / 'excluded.csv', sorted(excluded, key=lambda r: (r['jar'], r['class_name'])),
              ['jar', 'class_name', 'source_file', 'reason'])
    by_jar = {}
    for row in rows:
        by_jar.setdefault(row['jar'], []).append(row)
    jars = []
    for name, entries in sorted(by_jar.items()):
        compared = [r for r in entries if r['status'] == 'compared']
        count = sum(r['v0_tokens'] + r['v1_tokens'] for r in compared)
        jars.append(dict(jar=name, classes=len(entries), compared=len(compared),
                         failures=sum(r['status'] == 'decompilation_failure' for r in entries),
                         outliers=sum(r.get('outlier', False) for r in entries),
                         v0_diagnostics=sum(r.get('v0_diagnostic', False) for r in entries),
                         v1_diagnostics=sum(r.get('v1_diagnostic', False) for r in entries),
                         weighted_diff=100 * sum(r['edits'] for r in compared) / count if count else None))
    jars.sort(key=lambda r: -(r['weighted_diff'] or 0))
    write_csv(output / 'jars.csv', jars, ['jar', 'classes', 'compared', 'failures', 'outliers', 'v0_diagnostics', 'v1_diagnostics', 'weighted_diff'])
    summary = dict(jars=len(jars), classes=len(rows),
                   non_java_source_excluded=sum(r['reason'] == 'non-java-source' for r in excluded),
                   unknown_source_excluded=sum(r['reason'] == 'unknown-source' for r in excluded), compared=sum(r['status'] == 'compared' for r in rows),
                   unique_code_comparisons=len(scores), package_metadata=sum(r.get('class_kind') == 'package-metadata' for r in rows),
                   synthetic_classes=sum(r.get('class_kind') == 'synthetic' for r in rows),
                   unique_class_hashes=len({r['class_sha256'] for r in rows}),
                   failures=sum(r['status'] == 'decompilation_failure' for r in rows),
                   unscored=sum(r['status'] not in ('compared', 'decompilation_failure') for r in rows),
                   median=statistics.median(scores) if scores else None, p95=percentile(scores, .95),
                   p99=percentile(scores, .99), outliers=sum(r.get('outlier', False) for r in rows),
                   v0_diagnostics=sum(r.get('v0_diagnostic', False) for r in rows),
                   v1_diagnostics=sum(r.get('v1_diagnostic', False) for r in rows),
                   v0_encoding_warnings=sum(r.get('v0_encoding_warning', False) for r in rows),
                   v1_encoding_warnings=sum(r.get('v1_encoding_warning', False) for r in rows),
                   input_errors=errors, runtime=manifest)
    (output / 'summary.json').write_text(json.dumps(summary, indent=2), encoding='utf-8')
    # Escape arbitrary class names and errors before embedding in HTML.
    def cell(value):
        return '<td>' + html.escape(str(value)) + '</td>'
    def link(row, key):
        path = row.get(key)
        return '<td><a href="' + html.escape(path, quote=True) + '">' + key.removesuffix('_path') + '</a></td>' if path else '<td>—</td>'
    candidates = [r for r in rows if r.get('outlier') or r.get('v0_diagnostic') or r.get('v1_diagnostic') or r['status'] != 'compared']
    page = ['<!doctype html><meta charset="utf-8"><title>JD differential audit</title>',
            '<style>body{font:15px system-ui;margin:2rem;color:#222}table{border-collapse:collapse;width:100%}td,th{padding:.5rem;text-align:left;border-bottom:1px solid #ddd}th{position:sticky;top:0;background:#eee}a{color:#1454a0}</style>',
            '<h1>JD differential audit — Java sources only</h1>', '<p>High divergence is a triage signal, not proof of a bug.</p>',
            '<p><a href="classes.csv">Java classes</a> · <a href="excluded.csv">Excluded source units</a> · <a href="jars.csv">JAR scores</a> · <a href="summary.json">Run metadata</a></p>',
            '<pre>' + html.escape(json.dumps({k:v for k,v in summary.items() if k != 'runtime'}, indent=2)) + '</pre>',
            '<h2>Outliers, diagnostics and incomplete comparisons</h2><table><thead><tr><th>JAR</th><th>Class</th><th>Status</th><th>Diff %</th><th>v0</th><th>v1</th><th>Raw diff</th></tr></thead><tbody>']
    for r in candidates:
        page.append('<tr>' + cell(r['jar']) + cell(r['class_name']) + cell(r['status'] + ('; v0 fallback' if r.get('v0_diagnostic') else '') + ('; v1 fallback' if r.get('v1_diagnostic') else '')) + cell(f'{r["diff_percent"]:.2f}' if 'diff_percent' in r else '—') + ''.join(link(r,k) for k in ('v0_path','v1_path','diff_path')) + '</tr>')
    page.append('</tbody></table>')
    (output / 'index.html').write_text('\n'.join(page), encoding='utf-8')
    print(json.dumps({k:v for k,v in summary.items() if k != 'runtime'}, indent=2), flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--corpus', type=Path, help='Maven coordinate list')
    parser.add_argument('--jars', type=Path, nargs='*', default=[], help='Local JARs or directories')
    parser.add_argument('--cache', type=Path, default=ROOT / 'target' / 'corpus')
    parser.add_argument('--output', type=Path, default=ROOT / 'target' / 'report')
    parser.add_argument('--jobs', type=int, default=2)
    parser.add_argument('--timeout', type=int, default=300, help='Per-engine/JAR timeout, seconds')
    parser.add_argument('--heap', default='768m', help='Max heap per worker JVM')
    parser.add_argument('--limit-classes', type=int, default=0, help='Optional per-JAR limit for smoke tests')
    parser.add_argument('--max-tokens', type=int, default=100000)
    parser.add_argument('--include-nested', action='store_true')
    args = parser.parse_args()
    if not args.corpus and not args.jars:
        args.corpus = ROOT / 'corpus.txt'
    if args.jobs < 1 or args.timeout < 1 or args.limit_classes < 0 or args.max_tokens < 1:
        parser.error('Invalid job, timeout or size limit')
    args.output = args.output.resolve()
    args.output.mkdir(parents=True, exist_ok=True)
    args.cache.mkdir(parents=True, exist_ok=True)
    manifest = fingerprint()
    rows, errors, inputs, excluded = [], [], {}, []
    if args.corpus:
        for line in args.corpus.read_text(encoding='utf-8').splitlines():
            coord = line.strip()
            if coord and not coord.startswith('#'):
                inputs[coord] = None
    for path in args.jars:
        for jar in sorted(path.rglob('*.jar')) if path.is_dir() else [path]:
            inputs[str(jar.resolve())] = jar.resolve()
    if not inputs:
        parser.error('No input JARs')
    def task(label, path):
        omitted = []
        result = scan(label, path if path else fetch(label, args.cache), args.output, manifest, args, omitted)
        return result, omitted
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.jobs) as executor:
        futures = {executor.submit(task, label, path): label for label, path in inputs.items()}
        for future in concurrent.futures.as_completed(futures):
            try:
                result, omitted = future.result()
                rows.extend(result)
                excluded.extend(omitted)
            except Exception as error:
                errors.append({'jar': futures[future], 'error': str(error)})
                print(f'{futures[future]}: {error}', flush=True)
    report(rows, errors, args.output, manifest, excluded)
    return 1 if errors or not rows else 0


if __name__ == '__main__':
    raise SystemExit(main())
