# JD differential audit

An opt-in, headless comparison of the two independent JD decompilers. It uses their native printer/loader APIs (the same APIs wrapped by Transformer API) with separate classpaths and separate JVMs so that each release retains its own version of `jd-util`, BCEL, and other dependencies. Nothing is added to the published Transformer API artifact or its normal tests.

## Run

Requirements: JDK 17+ (use a newer JDK to examine newer bytecode), Maven, Python 3.11+, curl. From the repository root:

```sh
mvn -B -f audit/pom.xml -Pv0 clean package
mvn -B -f audit/pom.xml -Pv1 clean package
python3 audit/audit.py --jobs 4
```

The default corpus contains 100 pinned Maven Central library releases chosen for Java bytecode, cached under `audit/target/corpus/`. The defaults use JD-Core v0 **0.8.32** and JD-Core (v1) **1.3.7**. To compare other versions, including snapshots installed locally, rebuild the respective profile with `-Djd.v0.version=...` or `-Djd.v1.version=...` (use `clean` to avoid stale dependency JARs).

```sh
# Alternative corpus, one groupId:artifactId:version per line
python3 audit/audit.py --corpus my-corpus.txt --jobs 4

# Local JAR files or directories; directories are scanned recursively
python3 audit/audit.py --jars /path/to/one.jar /path/to/jars --output audit/target/local-report

# Quick smoke test (first five sorted source units in a JAR)
python3 audit/audit.py --jars /path/to/one.jar --limit-classes 5 --output audit/target/smoke
```

The audit selects only classes whose original classfile `SourceFile` attribute ends in `.java`. Classes from Kotlin, Scala, Groovy and other languages are excluded even from mixed-language JARs, and missing/unknown source metadata is excluded rather than guessed. This is a conservative metadata heuristic, not proof of the compiler used; Java bytecode without a source attribute is omitted. Excluded source units are listed in `excluded.csv`, not scored or sent to either worker. The audit does not execute classes in the corpus. It uses the same base JAR contents and running JDK's platform resources for each decompiler. Third-party dependencies outside the target JAR are deliberately not resolved; unresolved types can influence the output. Base entries of multi-release JARs are audited, not `META-INF/versions/*`. Likely nested classes (a `$` name whose outer class is in the JAR) are normally covered through their outer source; use `--include-nested` to explicitly audit them too. `module-info.class` is excluded. No assumption is made about which engine is correct.

## Scoring and results

Both workers enable native source line-number realignment, while leaving printed line numbers and metadata disabled. This reduces differences caused by member layout when the bytecode includes usable line numbers. Abstract methods and other members without line-number entries can still be emitted in different orders.

For each source unit, both outputs are tokenized, dropping whitespace, comments and leading imports but preserving identifiers, literal spellings and operators. Isolated UTF-16 surrogates in engine output are written as Java Unicode escapes to retain the data in UTF-8; these cases are explicitly flagged in the CSV. The exact longest common token subsequence is computed using bit-parallel DP. The score is `100 * (A+B-2*LCS)/(A+B)`; it is symmetric and 0–100%. This is a lexical heuristic, not a Java parser or semantic equivalence test. Import resolution, reordered methods, different local names, compiler-specific idioms and differences in valid Java reconstruction can create false positives. Known fallback markers (`// Byte code:` in v0 and `assert false : "Decompilation failed at line #... -> offsets [...]"` in v1) are flagged separately from the numerical score. Other diagnostics may still need manual inspection. Scores alone may miss bugs shared by both engines or small but semantically important changes.

The 99th percentile is computed for each bytecode-major-version and output-token-size group (small <100, medium <1000, large <10000, huge thereafter), with a size-only fallback for groups under 100 observations, then a global fallback. `package-info` metadata and classes with JVM `ACC_SYNTHETIC` are scored and listed, but excluded from the code-outlier baseline; annotations and deliberately omitted compiler-generated classes dominated the initial tail. Their diagnostic markers and failures remain visible. Ties at the threshold are included, except zero scores. Identical class hashes with identical token counts and edit counts are counted once for the baseline, but all occurrences are listed; this avoids overweighting repeated releases while allowing different scores caused by surrounding classes. A JAR's weighted score is the total edited tokens divided by the combined token count of successfully compared units, not an average of percentages. Failures are separate from diff scores.

Open `audit/target/report/index.html` (or the chosen `--output` directory). It links to:

* `classes.csv`: every selected Java class, its declared source filename, original JAR and class SHA-256, bytecode major version, score, threshold, both engine statuses and raw source/error paths.
* `excluded.csv`: non-Java and unknown-source units, source filename when available, and exclusion reason.
* `jars.csv`: aggregate counts and weighted diff percentages, with failures separately counted.
* `summary.json`: distribution, totals, dependency fingerprints and Java runtime, and input errors.
* `evidence/`: both raw sources or stack traces, and unified source diffs for outliers and known fallback markers.

The worker JVMs are bounded by `--heap` (default 768m) and `--timeout` (default 300 seconds per engine and JAR). The driver runs at most `--jobs` JVMs concurrently. Successful and failed class outputs are retained under a key derived from the archive, selected classes and complete runtime fingerprint. Rerunning the same command reuses completed classes and retries incomplete ones; changing worker preferences (such as enabling line realignment) invalidates the cache through the worker fingerprint; use a fresh output directory when migrating from earlier audit settings so old raw evidence is not retained alongside the new report; delete the corresponding evidence folder to retry recorded errors. Large token sequences over `--max-tokens` (default 100000) are marked unscored. Reports are generated even if individual inputs fail; the process exits nonzero for input errors or an empty corpus.

Use the ranked results to inspect both sources against `javap -c -p`, the matching sources JAR or a third decompiler. Confirm a suspected bug by recompiling the source and running targeted or upstream tests; a large score is only a triage signal.

Run the Python unit tests with `cd audit && python3 -m unittest -v`.
