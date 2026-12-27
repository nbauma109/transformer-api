# Transformer CLI

Command line front end of Transformer API. It decompiles `.class` files, JARs (and other ZIP archives, such as WARs) and
folders of classes.

## Build

It requires JDK 25 and is built from the library in this repository. From the root of the repository:

```sh
mvn -B -DskipTests -Dgpg.skip=true install
mvn -B -f cli/pom.xml -Drevision="$(mvn -q -B help:evaluate -Dexpression=project.version -DforceStdout)" package
```

The result is a single runnable JAR, `cli/target/transformer-cli-<version>.jar`, which is also attached to each GitHub
release.

## Use

```
java -jar transformer-cli.jar [options] <class, JAR or folder>...
```

| Option | Effect |
|---|---|
| `-e`, `--engine <names>` | Decompilers to run, separated by commas, or `all`: `cfr`, `procyon`, `fernflower`, `vineflower` (default), `jadx`, `jd-v0`, `jd-v1` |
| `-o`, `--output <folder>` | Write `.java` files there instead of printing them. With several engines, which needs it, each one gets its own sub-folder |
| `-p`, `--patch` | Fill in the methods which one JD-Core fails on from the other one |
| `-l`, `--line-numbers` | Write the original line numbers |
| `-r`, `--realign` | Move the code to its original line numbers. The decompilers other than JD-Core keep their line number comments |
| `-h`, `--help` | Show the usage, as does running without any argument |
| `-v`, `--version` | Show the version |

A folder is read as the root of a class path, so its sub-folders are the packages. Nested classes are part of the source
of their outer class.

The exit status is 0 on success, 1 if something could not be decompiled (the rest still is) and 2 if the command line is
wrong.

For example, to compare the two JD-Core decompilers on a JAR:

```sh
java -jar transformer-cli.jar -e jd-v0,jd-v1 -o out some.jar
diff -r out/jd-v0 out/jd-v1
```
