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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

public class PolicyLoadingTest {

	private static final String NAME = "scijava_missing_explicit_policy_test";
	private static final PlatformPolicy TARGETS = p -> new Platform[] {
		Platform.parse("x86_64-unknown-linux-musl"),
		Platform.parse("x86_64-unknown-linux-gnu") };

	@Test
	public void queriesAndDirectLoadsShareTheSameOrder() {
		final LegacyLookupTest.Recorder recorder = new LegacyLookupTest.Recorder();
		assertFalse(NativeLibraryUtil.loadNativeLibrary(TARGETS, recorder, NAME, "custom"));
		assertEquals(NativeLibraryUtil.getPlatformLibraryPaths(TARGETS, "custom"), recorder.paths);
		assertEquals(16, recorder.paths.size());
	}

	@Test
	public void systemFailureRunsTheExplicitPolicyOnce() {
		final JniExtractor original = NativeLoader.getJniExtractor();
		final LegacyLookupTest.Recorder recorder = new LegacyLookupTest.Recorder();
		final AtomicInteger calls = new AtomicInteger();
		try {
			NativeLoader.setJniExtractor(recorder);
			NativeLoader.loadLibrary(p -> {
				calls.incrementAndGet();
				return TARGETS.resolve(p);
			}, NAME, "extra");
			fail("Missing library should fail");
		}
		catch (final IOException e) {
			assertTrue(e.getCause() instanceof UnsatisfiedLinkError);
			assertEquals(1, calls.get());
			assertEquals(NativeLibraryUtil.getPlatformLibraryPaths(TARGETS, "extra"), recorder.paths);
		}
		finally {
			NativeLoader.setJniExtractor(original);
		}
	}

	@Test
	public void pluginCanDelegateResourceLookupToItsParent() throws Exception {
		final URL classes = NativeLoader.class.getProtectionDomain().getCodeSource().getLocation();
		class Plugin extends URLClassLoader {
			Plugin() {
				super(new URL[] { classes }, NativeLoader.class.getClassLoader());
			}

			Class<?> localLoader() throws ClassNotFoundException {
				return findClass(NativeLoader.class.getName());
			}
		}
		try (Plugin plugin = new Plugin()) {
			final Class<?> loader = plugin.localLoader();
			assertNotSame(NativeLoader.class, loader);
			assertSame(NativeLibraryUtil.class, plugin.loadClass(NativeLibraryUtil.class.getName()));
			final LegacyLookupTest.Recorder recorder = new LegacyLookupTest.Recorder();
			loader.getMethod("setJniExtractor", JniExtractor.class).invoke(null, recorder);
			assertMissing(loader.getMethod("loadLibrary", String.class, String[].class),
				NAME, new String[0]);
			recorder.paths.clear();
			assertMissing(loader.getMethod("loadLibrary", PlatformPolicy.class,
				String.class, String[].class), TARGETS, NAME, new String[0]);
			assertEquals(NativeLibraryUtil.getPlatformLibraryPaths(TARGETS), recorder.paths);
		}
	}

	private static void assertMissing(final Method method, final Object... args) throws Exception {
		try {
			method.invoke(null, args);
			fail("Missing library should fail");
		}
		catch (final InvocationTargetException e) {
			assertTrue(e.getCause().toString(), e.getCause() instanceof IOException);
		}
	}

	@Test
	public void failureAfterAHitDoesNotTryOtherTargets() throws IOException {
		final File missing = java.nio.file.Files.createTempDirectory(NAME).resolve(NAME).toFile();
		missing.getParentFile().deleteOnExit();
		for (final boolean io : new boolean[] { true, false }) {
			final LegacyLookupTest.Recorder recorder = new LegacyLookupTest.Recorder() {
				@Override
				public File extractJni(final String path, final String name) throws IOException {
					super.extractJni(path, name);
					if (io) throw new IOException("cannot extract");
					// A non-existent file makes the actual System.load fail.
					return missing;
				}
			};
			assertFalse(NativeLibraryUtil.loadNativeLibrary(TARGETS, recorder, NAME,
				new String[] { null }));
			assertEquals(1, recorder.paths.size());
		}
	}

	@Test
	public void versionedLookupUsesTheExplicitPolicy() {
		final AtomicInteger calls = new AtomicInteger();
		assertFalse(NativeLibraryUtil.loadVersionedNativeLibrary(p -> {
			calls.incrementAndGet();
			return TARGETS.resolve(p);
		}, getClass(), NAME));
		assertEquals(1, calls.get());
	}

	@Test(expected = NullPointerException.class)
	public void explicitNullDoesNotSelectTheLegacyOverload() throws IOException {
		NativeLoader.loadLibrary((PlatformPolicy) null, NAME);
	}
}
