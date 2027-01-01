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

import static org.junit.Assert.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PlatformTest {

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private static final String EXEC = "1000-2000 r-xp 00000000 00:1f 42  ";

	private Platform detect(final String... lines) throws IOException {
		final Path home = temp.getRoot().toPath();
		final Path maps = Files.write(home.resolve("maps"), Arrays.asList(lines));
		return PlatformDetector.detect("AMD64", "Linux", maps.toString(), home.toString());
	}

	@Test
	public void explicitTargetsDoNotRequireDetectorSupport() {
		final Platform target = Platform.parse("LoongArch64-unknown-Linux-musl");
		assertEquals("loongarch64-unknown-linux-musl", target.getIdentifier().get());
		assertEquals(Platform.of("loongarch64", "unknown", "linux", "musl"), target);
		assertEquals("gnu", target.withEnvironment("gnu").getEnvironment().get());
		assertEquals("musl", target.getEnvironment().get());
	}

	@Test
	public void rejectsInvalidAndNonConcreteTargets() {
		for (final String id : new String[] { "a-b-c", "a--c-d", "a-b-c-", "a-b-c-d-e",
			"x86_64-unknown-linux-unknown", "x86_64-any-linux-any", "../a-b-c-d",
			"a-b-c-d\\e", "a-b-..-d", "a-b-c- d" })
		{
			try {
				Platform.parse(id);
				fail(id);
			}
			catch (final IllegalArgumentException expected) { /* invalid */ }
		}
	}

	@Test
	public void recognizesExecutableBasenamesOnly() throws IOException {
		assertEquals(Platform.parse("x86_64-unknown-linux-gnu"), detect(
			EXEC + "/nix/store/with spaces/libc.so.6", EXEC + "/lib/ld-linux-x86-64.so.2"));
		assertEquals("musl", detect(EXEC + "/lib/libc.musl-x86_64.so.1 (deleted)",
			EXEC + "/lib/ld-musl-x86_64.so.1").getEnvironment().get());
		assertFalse(detect("", "not a map", EXEC + "/ld-musl-x86_64.so.1/other.so",
			"1-2 r--p 0 00:00 1 /lib/libc.so.6", EXEC + "[vdso]").getIdentifier().isPresent());
	}

	@Test
	public void releaseCanFillGapsButNotResolveConflicts() throws IOException {
		final Path home = temp.getRoot().toPath();
		final String missing = home.resolve("no-proc").toString();
		Files.write(home.resolve("release"), Arrays.asList("OS_NAME=\"Linux\""));
		final Platform empty = PlatformDetector.detect("arm64", "linux", missing, home.toString());
		assertFalse(empty.hasEnvironmentConflict());
		assertFalse(empty.getIdentifier().isPresent());
		Files.write(home.resolve("release"), Arrays.asList("LIBC=\"musl\""));
		for (final String arch : new String[] { "aarch64", "arm64" }) {
			assertEquals(Platform.parse("aarch64-unknown-linux-musl"),
				PlatformDetector.detect(arch, "linux", missing, home.toString()));
		}
		final Platform conflict = detect(EXEC + "/lib/libc.so.6");
		assertTrue(conflict.hasEnvironmentConflict());
		assertFalse(conflict.getIdentifier().isPresent());
		assertFalse(conflict.withEnvironment("gnu").hasEnvironmentConflict());
		assertTrue(detect(EXEC + "/lib/ld-musl-x86_64.so.1", EXEC + "/lib/libc-2.31.so")
			.hasEnvironmentConflict());
		assertFalse(PlatformDetector.detect("amd64", "Windows 11", missing, home.toString())
			.getEnvironment().isPresent());
	}

	@Test
	public void legacyPlatformsDoNotConsultLinuxFiles() {
		// No filesystem paths available on this platform.
		for (final String os : new String[] { "Windows 11", "Mac OS X", "AIX" }) {
			assertFalse(PlatformDetector.detect("amd64", os, null, null)
				.getEnvironment().isPresent());
		}
	}

	@Test
	public void unreadableFilenameBytesDoNotHideOtherMappings() throws IOException {
		final Path home = temp.getRoot().toPath();
		final String text = EXEC + "/lib/libc.musl-x86_64.so.1\n" + EXEC + "/tmp/other-?\n";
		final byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		bytes[text.indexOf('?')] = (byte) 0xff;
		final Path maps = Files.write(home.resolve("maps"), bytes);
		assertEquals("musl", PlatformDetector.detect("amd64", "Linux", maps.toString(),
			home.toString()).getEnvironment().get());
	}

	@Test
	public void conflictingReleaseLinesNeverSelectAnAbi() throws IOException {
		final Path release = temp.getRoot().toPath().resolve("release");
		Files.write(release, Arrays.asList("LIBC=\"gnu\"", "LIBC=\"gnu\""));
		assertEquals("gnu", detect().getEnvironment().get());
		Files.write(release, Arrays.asList("LIBC=\"gnu\"", "LIBC=\"musl\""));
		assertTrue(detect().hasEnvironmentConflict());
		assertTrue(detect(EXEC + "/lib/libc.so.6").hasEnvironmentConflict());
	}

	@Test
	public void loaderCanBeOutsideTheMultiarchDirectory() throws IOException {
		Assume.assumeTrue("Linux".equals(System.getProperty("os.name")));
		final Path root = temp.getRoot().toPath();
		final Path multiarch = Files.createDirectories(root.resolve("usr/lib/x86_64-linux-musl"));
		final Path libc = Files.createFile(multiarch.resolve("libc.so"));
		final String loader = "ld-musl-x86_64.so.1";
		Files.createSymbolicLink(multiarch.resolve(loader), root.resolve("missing"));
		Files.createFile(root.resolve("usr/lib").resolve(loader));
		assertFalse(PlatformDetector.hasMuslAlias(libc.toString(), "x86_64", root));
		Files.createSymbolicLink(temp.newFolder("lib").toPath().resolve(loader), libc);
		assertTrue(PlatformDetector.hasMuslAlias(libc.toString(), "x86_64", root));
	}

	@Test
	public void onlyRecognizesAliasesOfTheMappedLibc() throws IOException {
		Assume.assumeTrue("Linux".equals(System.getProperty("os.name")));
		final Path libc = temp.newFile("libc.so").toPath();
		temp.newFile("ld-musl-unrelated.so.1");
		assertFalse(detect(EXEC + libc).getEnvironment().isPresent());
		Files.createSymbolicLink(libc.resolveSibling("ld-musl-x86_64.so.1"), libc);
		assertEquals("musl", detect(EXEC + libc).getEnvironment().get());
	}
}
