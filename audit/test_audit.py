import random
import struct
import tempfile
from pathlib import Path
from zipfile import ZipFile
import unittest
from audit import class_access_flags, class_source_file, classes, diagnostics, difference, percentile, rank, tokens


def class_with_source(name):
    # Minimal structurally valid SourceFile fixture; arbitrary constant pool UTF8
    # strings must not be confused with the class-level attribute.
    pool = [b'SourceFile', name.encode() if name else b'Fake.java', b'OtherAttribute', b'Sample']
    data = bytes.fromhex('cafebabe00000034') + struct.pack('>H', len(pool) + 1)
    data += b''.join(b'\x01' + struct.pack('>H', len(item)) + item for item in pool)
    # Class header, one interface entry, one field with other attr, zero methods.
    data += struct.pack('>HHHHHH', 0x21, 4, 4, 1, 4, 1)
    data += struct.pack('>HHHHHI', 0, 4, 4, 1, 3, 2) + b'xx'
    data += struct.pack('>H', 0)
    return data + (struct.pack('>HHIH', 1, 1, 2, 2) if name else struct.pack('>H', 0))


class AuditTest(unittest.TestCase):
    def test_java_source_selection_in_mixed_jar(self):
        names = {'p/J': 'J.java', 'p/K': 'K.kt', 'p/S': 'S.scala', 'p/G': 'G.groovy', 'p/U': None}
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'mixed.jar'
            with ZipFile(path, 'w') as archive:
                for name, source in names.items():
                    archive.writestr(name + '.class', class_with_source(source))
            excluded = []
            self.assertEqual([x[0] for x in classes(path, False, excluded)], ['p/J'])
            self.assertEqual({x['class_name']: x['reason'] for x in excluded},
                             {'p/K': 'non-java-source', 'p/S': 'non-java-source',
                              'p/G': 'non-java-source', 'p/U': 'unknown-source'})
        self.assertIsNone(class_source_file(class_with_source('J.java')[:-1]))
        self.assertIsNone(class_source_file(class_with_source(None)))

    def test_normalization_preserves_literals_and_operators(self):
        a = 'package p; import java.util.Map; class C { String s = "// a /* b */"; int n = 1 + 2; }'
        b = 'package p; /* 10 */ import java.util.List;\nclass C{String s="// a /* b */";int n=1+2;}'
        self.assertEqual(tokens(a), tokens(b))
        self.assertNotEqual(tokens(a), tokens(b.replace('1+2', '1-2')))
        self.assertNotEqual(tokens(a), tokens(b.replace('/* b */', '/* c */')))
        self.assertEqual(tokens('"""\nx // comment\n"""'), ['"""\nx // comment\n"""'])
        self.assertNotEqual(tokens('a++ + b'), tokens('a + ++b'))

    def test_classfile_flags(self):
        # Header, constant_pool_count=3, one CONSTANT_Long (two slots), flags.
        prefix = bytes.fromhex('cafebabe000000340003050000000000000000')
        self.assertEqual(class_access_flags(prefix + bytes.fromhex('1030')), 0x1030)
        self.assertIsNone(class_access_flags(prefix[:11]))
        self.assertIsNone(class_access_flags(b'bad'))

    def test_diagnostics(self):
        self.assertTrue(diagnostics('  // Byte code:\n', 'v0'))
        self.assertFalse(diagnostics('String s = "// Byte code:";', 'v0'))
        self.assertTrue(diagnostics('    assert false : "Decompilation failed at line #148 -> offsets [0]";', 'v1'))
        self.assertFalse(diagnostics('assert false : "other assertion";', 'v1'))

    def test_distance_matches_reference_and_is_symmetric(self):
        randomizer = random.Random(42)
        for _ in range(300):
            a = randomizer.choices('abcd', k=randomizer.randrange(20))
            b = randomizer.choices('abcd', k=randomizer.randrange(20))
            row = [0] * (len(b) + 1)
            for x in a:
                previous = row[:]
                for j, y in enumerate(b, 1):
                    row[j] = previous[j - 1] + 1 if x == y else max(row[j - 1], previous[j])
            expected = len(a) + len(b) - 2 * row[-1]
            self.assertEqual(difference(a, b)[0], expected)
            self.assertEqual(difference(a, b), difference(b, a))
        self.assertEqual(difference([], []), (0, 0.0))
        self.assertEqual(difference(['x'], []), (1, 100.0))

    def test_outliers_and_duplicate_scores(self):
        rows = [dict(status='compared', class_name='C'+str(i), class_sha256=str(i), major=52, v0_tokens=100,
                     v1_tokens=100, edits=2*i, diff_percent=float(i)) for i in range(100)]
        rows.append(rows[-1].copy())
        rows.append(dict(status='decompilation_failure'))
        rows.append(dict(status='compared', class_name='p/package-info', diff_percent=100.0))
        rows.append(dict(status='compared', class_name='p/Synthetic', class_kind='synthetic', diff_percent=100.0))
        scores = rank(rows)
        self.assertEqual(len(scores), 100)
        self.assertEqual(percentile(scores, .99), 98)
        self.assertTrue(rows[98]['outlier'])
        self.assertTrue(rows[99]['outlier'])
        self.assertTrue(rows[100]['duplicate'])
        self.assertFalse(rows[100]['outlier'])
        self.assertFalse(rows[101]['outlier'])
        self.assertFalse(rows[102]['outlier'])
        self.assertEqual(rows[102]['baseline'], 'package-metadata')
        self.assertFalse(rows[103]['outlier'])
        self.assertEqual(rows[103]['baseline'], 'synthetic')


if __name__ == '__main__':
    unittest.main()
