/*
 * #%L
 * Native library loader for extracting and loading native libraries from Java.
 * %%
 * Copyright (C) 2010 - 2026 SciJava developers.
 * %%
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 * #L%
 */

package org.scijava.nativelib;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.regex.Pattern;

/** Best-effort process ABI detection. Never executes a program or loads a DSO. */
final class PlatformDetector {

	private static final Pattern MUSL = Pattern.compile(
		"(?:ld-musl-|libc\\.musl-)[a-zA-Z0-9_.-]+\\.so\\.1");
	private static final Pattern GNU = Pattern.compile(
		"libc\\.so\\.6|(?:libc|ld)-2\\.[0-9]+\\.so|ld-linux[^/]*\\.so\\.[0-9]+");
	private static final Pattern COLUMNS = Pattern.compile("\\s+");

	private PlatformDetector() {}

	private enum Evidence {
		NONE, GNU, MUSL, CONFLICT;

		Evidence combine(final Evidence other) {
			if (this == NONE) return other;
			return other == NONE || this == other ? this : CONFLICT;
		}
	}

	static Platform current() {
		return detect(property("os.arch"), property("os.name"),
			"/proc/self/maps", property("java.home"));
	}

	private static String property(final String name) {
		try {
			return System.getProperty(name, "");
		}
		catch (final SecurityException denied) {
			return "";
		}
	}

	static Platform detect(final String architecture, final String osName,
		final String maps, final String javaHome)
	{
		final String arch = architecture(architecture.toLowerCase(Locale.ROOT));
		final String os = operatingSystem(osName.toLowerCase(Locale.ROOT));
		Evidence abi = Evidence.NONE;
		if (supportsLookup(arch, os)) abi = mappings(maps, arch).combine(release(javaHome));
		return Platform.detected(arch, os, abi == Evidence.GNU ? "gnu" :
			abi == Evidence.MUSL ? "musl" : null, abi == Evidence.CONFLICT);
	}

	static boolean supportsLookup(final String arch, final String os) {
		return "linux".equals(os) && ("x86_64".equals(arch) || "aarch64".equals(arch));
	}

	private static String architecture(final String arch) {
		switch (arch) {
			case "amd64":
			case "x86_64": return "x86_64";
			case "arm64":
			case "aarch64": return "aarch64";
			default: return "unknown";
		}
	}

	private static String operatingSystem(final String os) {
		if (os.equals("linux") || os.equals("aix")) return os;
		if (os.startsWith("windows")) return "windows";
		if (os.startsWith("mac") || os.equals("darwin")) return "darwin";
		return "unknown";
	}

	private static Evidence mappings(final String maps, final String arch) {
		Evidence result = Evidence.NONE;
		// Linux pathnames are byte strings. Replace malformed UTF-8 instead of
		// failing the entire read when one unrelated mapping has a non-UTF-8 name.
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(
			Files.newInputStream(Paths.get(maps)), StandardCharsets.UTF_8)))
		{
			for (String line; (line = reader.readLine()) != null;) {
				final String[] fields = COLUMNS.split(line, 6);
				if (fields.length != 6 || !fields[1].contains("x") ||
					!fields[5].startsWith("/")) continue;
				final String path = fields[5].replaceFirst(" \\(deleted\\)$", "");
				final String name = path.substring(path.lastIndexOf('/') + 1);
				if (MUSL.matcher(name).matches() ||
					(name.equals("libc.so") && hasMuslAlias(path, arch, Paths.get("/"))))
				{
					result = result.combine(Evidence.MUSL);
				}
				else if (GNU.matcher(name).matches()) result = result.combine(Evidence.GNU);
				if (result == Evidence.CONFLICT) break;
			}
		}
		catch (final IOException | InvalidPathException | SecurityException unavailable) {
			return Evidence.NONE;
		}
		return result;
	}

	// The mapped file may be the resolved target of a loader symlink in a
	// Nix store directory or in /lib pointing into a multiarch directory.
	static boolean hasMuslAlias(final String path, final String arch, final Path root) {
		// Do not resolve a path containing the decoder's replacement character.
		if (path.indexOf(0xfffd) >= 0) return false;
		final Path file;
		try {
			file = Paths.get(path);
		}
		catch (final InvalidPathException invalid) {
			return false;
		}
		final String loader = "ld-musl-" + arch + ".so.1";
		for (final Path dir : new Path[] { file.getParent(), root.resolve("lib"),
			root.resolve("usr/lib"), root.resolve("lib64") })
		{
			try {
				if (Files.isSameFile(file, dir.resolve(loader))) return true;
			}
			catch (final IOException | SecurityException unavailable) {
				// A missing, dangling or inaccessible alias says nothing about the next.
			}
		}
		return false;
	}

	private static Evidence release(final String javaHome) {
		if (javaHome.isEmpty()) return Evidence.NONE;
		Evidence result = Evidence.NONE;
		try (BufferedReader reader = Files.newBufferedReader(Paths.get(javaHome, "release"))) {
			for (String line; (line = reader.readLine()) != null;) {
				if (line.equals("LIBC=\"gnu\"")) result = result.combine(Evidence.GNU);
				if (line.equals("LIBC=\"musl\"")) result = result.combine(Evidence.MUSL);
				if (result == Evidence.CONFLICT) break;
			}
		}
		catch (final IOException | InvalidPathException | SecurityException ignored) {
			// This optional build-time hint is not present on every JDK.
			return Evidence.NONE;
		}
		return result;
	}
}
