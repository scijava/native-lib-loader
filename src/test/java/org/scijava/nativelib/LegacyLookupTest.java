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

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.Test;

/** Regression tests for the original API, with no platform policy installed. */
public class LegacyLookupTest {

	private static final String NAME = "scijava_missing_legacy_lookup_test";
	private static final String PLATFORM = NativeLibraryUtil.getArchitecture()
		.name().toLowerCase(Locale.ENGLISH) + "/";

	// An unknown legacy architecture short-circuits before extraction.
	private static List<String> expected(final String... values) {
		if (NativeLibraryUtil.getArchitecture() == NativeLibraryUtil.Architecture.UNKNOWN) {
			return java.util.Collections.emptyList();
		}
		return Arrays.asList(values);
	}

	static class Recorder implements JniExtractor {
		final List<String> paths = new ArrayList<>();
		final List<String> names = new ArrayList<>();

		@Override
		public File extractJni(final String path, final String name) throws IOException {
			paths.add(path);
			names.add(name);
			return null;
		}

		@Override
		public void extractRegistered() {
			fail("Loading a JNI library must not implicitly extract dependencies");
		}
	}

	@Test
	public void searchesDefaultRootsThenAdditionalRootsInOrder() {
		final Recorder recorder = new Recorder();
		assertFalse(NativeLibraryUtil.loadNativeLibrary(recorder, NAME, "extra",
			"extra/", "", "last"));
		assertEquals(expected("natives/" + PLATFORM, PLATFORM,
			"META-INF/lib/" + PLATFORM, "extra/" + PLATFORM, "extra/" + PLATFORM,
			PLATFORM, "last/" + PLATFORM), recorder.paths);
		assertEquals(expected(NAME, NAME, NAME, NAME, NAME, NAME, NAME),
			recorder.names);
	}

	@Test
	public void nullVarargsMeansNoAdditionalRoots() {
		final Recorder recorder = new Recorder();
		assertFalse(NativeLibraryUtil.loadNativeLibrary(recorder, NAME, (String[]) null));
		assertEquals(expected("natives/" + PLATFORM, PLATFORM,
			"META-INF/lib/" + PLATFORM), recorder.paths);
		assertEquals(PLATFORM, NativeLibraryUtil.getPlatformLibraryPath(""));
		assertEquals("extra/" + PLATFORM, NativeLibraryUtil.getPlatformLibraryPath("extra/"));
	}

	@Test
	public void nullRootUsesTheDocumentedDefaultDirectory() {
		assertEquals("natives/" + PLATFORM, NativeLibraryUtil.getPlatformLibraryPath(null));
		final Recorder recorder = new Recorder();
		assertFalse(NativeLibraryUtil.loadNativeLibrary(recorder, NAME, new String[] { null }));
		assertEquals(expected("natives/" + PLATFORM, PLATFORM, "META-INF/lib/" + PLATFORM,
			"natives/" + PLATFORM), recorder.paths);
	}

	@Test
	public void extractionAndLinkErrorsStopTheSearch() {
		for (final boolean io : new boolean[] { true, false }) {
			final Recorder recorder = new Recorder() {
				@Override
				public File extractJni(final String path, final String name) throws IOException {
					super.extractJni(path, name);
					if (io) throw new IOException("cannot extract");
					throw new UnsatisfiedLinkError("cannot link");
				}
			};
			assertFalse(NativeLibraryUtil.loadNativeLibrary(recorder, NAME, "extra"));
			assertEquals(expected("natives/" + PLATFORM), recorder.paths);
		}
	}

	@Test
	public void systemFailureDelegatesAndPreservesOriginalCause() {
		final JniExtractor original = NativeLoader.getJniExtractor();
		final Recorder recorder = new Recorder();
		try {
			NativeLoader.setJniExtractor(recorder);
			NativeLoader.loadLibrary(NAME, "extra");
			fail("Missing library should fail");
		}
		catch (final IOException e) {
			assertTrue(e.getCause() instanceof UnsatisfiedLinkError);
			assertEquals(expected("natives/" + PLATFORM, PLATFORM,
				"META-INF/lib/" + PLATFORM, "extra/" + PLATFORM), recorder.paths);
		}
		finally {
			NativeLoader.setJniExtractor(original);
		}
	}

	@SuppressWarnings("deprecation")
	@Test
	public void classAndVersionedLookupsReturnFalseOnMissingResource() {
		assertFalse(NativeLibraryUtil.loadNativeLibrary(getClass(), NAME));
		assertFalse(NativeLibraryUtil.loadVersionedNativeLibrary(getClass(), NAME));
	}
}
