# Transformer API
[![Dependabot updates](https://img.shields.io/badge/Dependabot-Updates-025E8C?logo=dependabot&logoColor=white)](https://github.com/nbauma109/transformer-api/network/updates)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.nbauma109/transformer-api.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.nbauma109/transformer-api)
[![Maven Release](https://github.com/nbauma109/transformer-api/actions/workflows/maven.yml/badge.svg)](https://github.com/nbauma109/transformer-api/actions/workflows/maven.yml)
[![Github Release](https://github.com/nbauma109/transformer-api/actions/workflows/release.yml/badge.svg)](https://github.com/nbauma109/transformer-api/actions/workflows/release.yml)
[![Coverage Status](https://codecov.io/gh/nbauma109/transformer-api/branch/master/graph/badge.svg)](https://app.codecov.io/gh/nbauma109/transformer-api)

The Transformer API provides convenient access to different transformers (currently decompilers only) under a unified
API. The API is still subject to major changes, but only with a major version bump.

## Installation

<!-- dependency-snippets:start -->
### Maven

```xml
<dependency>
  <groupId>io.github.nbauma109</groupId>
  <artifactId>transformer-api</artifactId>
  <version>5.0.4</version>
</dependency>
```

### Gradle

```groovy
implementation 'io.github.nbauma109:transformer-api:5.0.4'
```

### Gradle Kotlin DSL

```kotlin
implementation("io.github.nbauma109:transformer-api:5.0.4")
```
<!-- dependency-snippets:end -->

## Usage

Currently, this API supports the following decompilers :

- Fernflower
- Vineflower (fork of Fernflower)
- Procyon
- CFR
- JD-Core V0 and V1
- JADX

Decompilers can be accessed either via `StandardTransformers.Decompilers.ENGINE_*` constants.

An example program decompiling a file using Vineflower (fork of Fernflower) is shown below:

```java
package demo;

import com.heliosdecompiler.transformerapi.StandardTransformers;
import com.heliosdecompiler.transformerapi.common.Loader;

import jd.core.DecompilationResult;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import org.apache.commons.io.IOUtils;

public class Sample {

    public byte[] load(String internalName) throws IOException {
        InputStream is = this.getClass().getResourceAsStream("/" + internalName + ".class");
        return is == null ? null : IOUtils.toByteArray(is);
    }

    public boolean canLoad(String internalName) {
        return this.getClass().getResource("/" + internalName + ".class") != null;
    }

    
    public static void main(String[] args) {
        Sample sample = new Sample();
        Loader loader = new Loader(sample::canLoad, sample::load);
        Map<String, String> preferences = new HashMap<>();
        try {
            String ff = StandardTransformers.Decompilers.ENGINE_VINEFLOWER;
            DecompilationResult result =
                    StandardTransformers.decompile(
                            loader,
                            "java/lang/String",
                            preferences,
                            ff
                    );
            System.out.println(result.getDecompiledOutput());
        } catch (Exception e) {
            System.err.println(e);
        }
    }
}
```


### Patching methods which failed to decompile

JD-Core V0 and V1 sometimes give up on a method which the other one handles. `StandardTransformers.decompileAndPatch`
takes the same arguments as `decompile` and fills in such methods from the other JD-Core, marking each of them with a
`/* Patched from JD-Core V0 */` or `/* Patched from JD-Core V1 */` comment. A patched result has line numbers but no links.
With the other decompilers it is the same as `decompile`. A `Decompiler` offers the same through `decompileAndPatch` and
`decompileFromArchiveAndPatch`.

## Command line

The library decompiles `.class` files, JARs (and other ZIP archives, such as WARs) and folders of classes from the command
line. It runs with its dependencies on the class path, which Maven can gather, from the root of this repository, with:

```sh
mvn -DskipTests -Dgpg.skip=true package dependency:copy-dependencies -DincludeScope=runtime
java -cp "target/*:target/dependency/*" com.heliosdecompiler.transformerapi.cli.Main [options] <class, JAR or folder>...
```

On Windows, separate the class path entries with `;` instead of `:`.

| Option | Effect |
|---|---|
| `-e`, `--engine <names>` | Decompilers to run, separated by commas, or `all`: `cfr`, `procyon`, `fernflower`, `vineflower` (default), `jadx`, `jd-v0`, `jd-v1` |
| `-o`, `--output <folder>` | Write `.java` files there instead of printing them. With several engines, which needs it, each one gets its own sub-folder |
| `-p`, `--patch` | Fill in the methods which one JD-Core fails on from the other one |
| `-l`, `--line-numbers` | Write the original line numbers |
| `-r`, `--realign` | Move the code to its original line numbers. The decompilers other than JD-Core keep their line number comments |
| `-h`, `--help` | Show the usage, as does running without any argument |
| `-v`, `--version` | Show the versions of the library and of each decompiler |

A folder is read as the root of a class path, so its sub-folders are the packages. The exit status is 0 on success, 1 if
something could not be decompiled (the rest still is) and 2 if the command line is wrong.

## Features

- Agnostic loader utility
- In-memory decompilation (no temp files)

## Updates

This API will be updated as decompilers receive updates, which means fixes reach you faster.

## Software using transformer-api

### [JD-GUI DUO](https://github.com/nbauma109/jd-gui-duo) - Desktop GUI

![image](https://javadecompiler.org/jd-gui-duo/quick-outline.png)

### [ECD++](https://github.com/nbauma109/ecd) - Eclipse plugin

![image](https://javadecompiler.org/ecd/debug.png)

### Third-party

By [AgeloVito](https://github.com/AgeloVito) :

  * [JD Duo](https://mcpmarket.com/server/jd-duo)

Provides a comprehensive multi-decompiler toolkit and MCP server for Java, enabling deep analysis of bytecode and source code.

  * [jd-mcp-duo](https://github.com/agelovito/jd-mcp-duo)

A multi-decompiler MCP server and CLI toolkit for Java, supporting JD-Core v0 & v1, CFR, Procyon, Fernflower, Vineflower & JADX.

## JD differential audit

The optional [headless audit tool](audit/README.md) compares JD-Core v0 and JD-Core v1 across Java-source class units in a pinned corpus of 100 Maven Central JARs (or local JARs), ranks unusual token differences and preserves raw sources and failures for investigation.
