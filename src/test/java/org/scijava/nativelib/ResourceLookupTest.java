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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

import org.junit.Test;

public class ResourceLookupTest {

	private static final Platform GNU = Platform.parse("x86_64-unknown-linux-gnu");
	private static final Platform MUSL = GNU.withEnvironment("musl");
	private static final Platform MISSING = Platform.detected("x86_64", "linux", null, false);
	private static final String ANY = "x86_64-any-linux-any";

	private static List<String> expected(final String... ids) {
		final List<String> paths = new ArrayList<>();
		for (final String id : ids) {
			paths.add("natives/" + id + "/");
			paths.add(id + "/");
			paths.add("META-INF/lib/" + id + "/");
			paths.add("custom/" + id + "/");
		}
		return paths;
	}

	@Test
	public void onlyGnuHasLegacyAliasesInBothPolicies() {
		for (final PlatformPolicy policy : Arrays.asList(PlatformPolicy.STRICT,
			PlatformPolicy.COMPATIBLE))
		{
			assertEquals(expected("x86_64-unknown-linux-gnu", "linux_64", ANY),
				ResourceLookup.paths(GNU, policy, "custom"));
			assertEquals(expected("x86_64-unknown-linux-musl", ANY),
				ResourceLookup.paths(MUSL, policy, "custom/"));
			final Platform arm = Platform.parse("aarch64-unknown-linux-gnu");
			assertEquals(expected("aarch64-unknown-linux-gnu", "linux_arm64",
				"aarch64-any-linux-any"), ResourceLookup.paths(arm, policy, "custom"));
			assertEquals(expected("aarch64-unknown-linux-musl", "aarch64-any-linux-any"),
				ResourceLookup.paths(arm.withEnvironment("musl"), policy, "custom"));
		}
	}

	@Test
	public void compatibleDefaultsOnlyWhenEvidenceIsMissing() {
		assertEquals(expected(ANY), ResourceLookup.paths(MISSING, PlatformPolicy.STRICT, "custom"));
		assertEquals(expected("x86_64-unknown-linux-gnu", "linux_64", ANY),
			ResourceLookup.paths(MISSING, PlatformPolicy.COMPATIBLE, "custom"));
		final Platform conflict = Platform.detected("x86_64", "linux", null, true);
		assertEquals(expected(ANY), ResourceLookup.paths(conflict, PlatformPolicy.COMPATIBLE, "custom"));
		assertEquals(expected(ANY), ResourceLookup.paths(conflict, PlatformPolicy.STRICT, "custom"));
	}

	@Test
	public void expandsEachTargetAndItsAliasesBeforeSharedWildcards() {
		assertEquals(expected("x86_64-unknown-linux-gnu", "linux_64",
			"x86_64-unknown-linux-musl", ANY), NativeLibraryUtil.getPlatformLibraryPaths(
				p -> new Platform[] { GNU, MUSL, GNU }, "custom"));
	}

	@Test
	public void noTargetsNeverIntroducesUnknownOrAnotherArchitecture() {
		final PlatformPolicy empty = p -> new Platform[0];
		assertEquals(expected(ANY), ResourceLookup.paths(MISSING, empty, "custom"));
		assertTrue(ResourceLookup.paths(Platform.detected("unknown", "linux", null,
			false), empty).isEmpty());
	}

	@Test(expected = UnsupportedOperationException.class)
	public void openTargetsProduceImmutablePaths() {
		final List<String> paths = NativeLibraryUtil.getPlatformLibraryPaths(
			p -> new Platform[] { Platform.parse("loongarch64-unknown-linux-gnu") }, "custom");
		assertEquals(expected("loongarch64-unknown-linux-gnu", "loongarch64-any-linux-any"), paths);
		paths.clear();
	}

	@Test
	public void missingOrDeniedPropertiesDoNotTriggerLegacyLookup() {
		final Properties original = System.getProperties();
		try {
			for (final String key : Arrays.asList("os.arch", "os.name")) {
				for (final boolean denied : new boolean[] { true, false }) {
					final Properties restricted = new Properties() {
						@Override
						public String getProperty(final String name) {
							if (!key.equals(name)) return super.getProperty(name);
							if (denied) throw new SecurityException(name);
							return null;
						}
					};
					restricted.putAll(original);
					System.setProperties(restricted);
					assertTrue(NativeLibraryUtil.getPlatformLibraryPaths(PlatformPolicy.STRICT).isEmpty());
					assertTrue(NativeLibraryUtil.getPlatformLibraryPaths(PlatformPolicy.COMPATIBLE).isEmpty());
				}
			}
		}
		finally {
			System.setProperties(original);
		}
	}

	@Test
	public void nullAdditionalRootIsTheDefaultRoot() {
		final List<String> paths = ResourceLookup.paths(MUSL, PlatformPolicy.STRICT,
			new String[] { null });
		assertEquals("natives/x86_64-unknown-linux-musl/", paths.get(0));
		assertEquals(paths.get(0), paths.get(3));
	}

	@Test(expected = NullPointerException.class)
	public void rejectsNullPolicy() {
		NativeLibraryUtil.getPlatformLibraryPaths(null);
	}

	@Test(expected = NullPointerException.class)
	public void rejectsNullArray() {
		ResourceLookup.paths(GNU, p -> null);
	}

	@Test(expected = NullPointerException.class)
	public void rejectsNullElement() {
		ResourceLookup.paths(GNU, p -> new Platform[] { GNU, null });
	}

	@Test(expected = IllegalArgumentException.class)
	public void rejectsIncompleteTarget() {
		ResourceLookup.paths(GNU, p -> new Platform[] { MISSING });
	}
}
