[![Maven Central](https://img.shields.io/maven-central/v/org.scijava/native-lib-loader.svg)](http://search.maven.org/#search%7Cgav%7C1%7Cg%3A%22org.scijava%22%20AND%20a%3A%22native-lib-loader%22)
[![Build Status](https://github.com/scijava/native-lib-loader/actions/workflows/build.yml/badge.svg)](https://github.com/scijava/native-lib-loader/actions/workflows/build.yml)

# About native library loader

The native library loader is a utility that assists with loading native
libraries from Java. It provides the ability to painlessly identify, extract
and load the correct platform-specific native library from a JAR file.


##### License

Simplified BSD License


# Usage

### Add dependency

Search Maven Central for [latest version](http://search.maven.org/#search|ga|1|a:native-lib-loader)
and add a dependency to your pom.xml.

```xml
<dependency>
    <groupId>org.scijava</groupId>
    <artifactId>native-lib-loader</artifactId>
    <version>x.y.z</version>
</dependency>
```

### Package native libraries

Native libraries should be packaged into a single jar file, with the
following directory & file structure:

```
/natives
  /linux_32
     libxxx[-vvv].so
  /linux_64
     libxxx[-vvv].so
  /osx_32
     libxxx[-vvv].dylib
  /osx_64
     libxxx[-vvv].dylib
  /osx_arm64
     libxxx[-vvv].dylib
  /windows_32
     xxx[-vvv].dll
  /windows_64
     xxx[-vvv].dll
  /windows_arm64
     xxx[-vvv].dll
  /aix_32
     libxxx[-vvv].so
     libxxx[-vvv].a
  /aix_64
     libxxx[-vvv].so
     libxxx[-vvv].a
```

Here "xxx" is the name of the native library and "-vvv" is an optional version number.
Depending on the platform at runtime, a native library will be unpacked into a temporary file
and will be loaded from there.

The version information will be grabbed from the MANIFEST.mf file
from "Implementation-Version" entry. So it's recommended to follow Java's
[package version information](https://docs.oracle.com/javase/tutorial/deployment/jar/packageman.html)
convention. 

### Load library

If you want to load 'awesome.dll' (on Windows) or 'libawesome.so' (on Linux or AIX),
simply do like this ...

```Java
NativeLoader.loadLibrary("awesome");
```

### Opt in to Linux ABI-aware resources

For a JAR supporting glibc and musl on Linux x86-64, keep the existing
file for older clients and add the musl build alongside it:

```text
natives/linux_64/libawesome.so
natives/x86_64-unknown-linux-musl/libawesome.so
```

Older loaders and unmodified legacy lookups still select `linux_64` even on
musl. To opt in for one call, use a policy as the first argument:

```java
// Try System.loadLibrary first, then look for a resource.
NativeLoader.loadLibrary(PlatformPolicy.STRICT, "awesome");

// Alternatively, skip system lookup and use a particular class loader.
boolean loaded = NativeLibraryUtil.loadNativeLibrary(PlatformPolicy.STRICT,
    new DefaultJniExtractor(MyClass.class), "awesome");
```

Both policies use the running process's executable mappings and the optional
`LIBC` field of the JDK `release` file. They do not identify the host distro.
On Linux x86-64 and AArch64 the order is as follows (substitute `aarch64`
for `x86_64` and `linux_arm64` for `linux_64` on AArch64):

| Environment | Resource directories, in order |
| --- | --- |
| glibc | `x86_64-unknown-linux-gnu`, `linux_64`, `x86_64-any-linux-any` |
| musl | `x86_64-unknown-linux-musl`, `x86_64-any-linux-any` |
| Missing evidence | `STRICT`: generic `any` only; `COMPATIBLE`: assume glibc |
| Conflicting evidence | Both: generic `any` only |

Only use the `any` directory for a build verified across environments.
Treating legacy names as GNU aliases is a migration convention, not proof of
compatibility. Move private musl builds out of the old directories before
opting in. Other platforms retain their original lookup with either built-in
policy. Policies do not control system libraries, dependencies resolved by
the OS, or `extractRegistered()`.

For each directory, all roots are searched in order: `natives/`, the JAR
root, `META-INF/lib/`, then additional roots. Only an absent resource
advances the search. Extraction or linking errors stop it. To inspect paths
without loading anything, or supply a target not known to the detector:

```java
PlatformPolicy target = p -> new Platform[] {
    Platform.parse("loongarch64-unknown-linux-gnu")
};
List<String> paths = NativeLibraryUtil.getPlatformLibraryPaths(target, "extra");
```

Custom policies return complete targets in preference order. Each target's
legacy alias follows it; generic directories come last. Authorize only
compatible targets: a wrong ABI can load successfully and crash later.
Direct `extractJni(path, name)` still uses the given path literally.

The built-in extractors publish each output file once per extractor. Requests
for the same resource URL reuse that file. A different URL targeting the same
filename in the same directory fails with an extraction error rather than
replacing a potentially mapped library. This also applies to pre-extracted
dependencies. Select the build before loading; changing policies cannot rebind
JNI methods. Custom extractors must protect their own output files.

The original method signatures are unchanged. A bare `null` in place of a
library name (e.g. `NativeLoader.loadLibrary(null, "extra")`) is ambiguous
when recompiling against the new overloads. Supply a non-null library name;
`(String[]) null` still means no additional search roots.

### Application-wide migration

An application can opt existing callers into the new lookup at startup,
before initializing plugins. No new system property is consulted.

```java
NativeLibraryUtil.setDefaultPlatformPolicy(PlatformPolicy.STRICT);
```

Calls that explicitly pass a policy use only that policy. Otherwise both
`NativeLoader` and `NativeLibraryUtil` use the application default for JAR
lookup, including the versioned and legacy class-based entry points. Without
an application default (or after `setDefaultPlatformPolicy(null)`), the
original signatures only search the original platform directories.

The default belongs to the defining class loader of `NativeLibraryUtil`.
Plugins sharing that class see the same setting and can also change it;
plugins with their own copy do not inherit it. Set it once, not around
individual calls. A lookup snapshots the default once; changing it does not
reload any libraries. Use thread-safe policies that do not retain shorter-lived
plugin class loaders. Custom extractors must return `null` on a missing path
to continue the search. The original `getArchitecture()` and singular
`getPlatformLibraryPath()` remain unchanged.
