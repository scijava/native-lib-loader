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
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Test;
import org.slf4j.LoggerFactory;

public class DefaultPlatformPolicyTest {

	private static final String NAME = "scijava_missing_default_policy_test";
	private static final PlatformPolicy CUSTOM = p -> new Platform[] {
		Platform.parse("example-unknown-linux-custom") };

	@After
	public void restoreLegacyLookup() {
		NativeLibraryUtil.setDefaultPlatformPolicy(null);
	}

	private static List<String> lookup() {
		final LegacyLookupTest.Recorder recorder = new LegacyLookupTest.Recorder();
		assertFalse(NativeLibraryUtil.loadNativeLibrary(recorder, NAME));
		return recorder.paths;
	}

	@Test
	public void defaultsAreOptInAndDoNotChangeExistingAccessors() {
		final List<String> legacy = lookup();
		final String path = NativeLibraryUtil.getPlatformLibraryPath("natives");
		for (final PlatformPolicy policy : Arrays.asList(PlatformPolicy.STRICT,
			PlatformPolicy.COMPATIBLE, CUSTOM))
		{
			NativeLibraryUtil.setDefaultPlatformPolicy(policy);
			assertEquals(NativeLibraryUtil.getPlatformLibraryPaths(policy), lookup());
			assertEquals(path, NativeLibraryUtil.getPlatformLibraryPath("natives"));
		}
		NativeLibraryUtil.setDefaultPlatformPolicy(null);
		assertEquals(legacy, lookup());
	}

	@SuppressWarnings("deprecation")
	@Test
	public void originalEntrypointsShareOneDefaultAndResolveOnce() {
		final AtomicInteger calls = new AtomicInteger();
		NativeLibraryUtil.setDefaultPlatformPolicy(p -> {
			calls.incrementAndGet();
			return CUSTOM.resolve(p);
		});
		assertEquals(0, calls.get());
		final JniExtractor original = NativeLoader.getJniExtractor();
		final LegacyLookupTest.Recorder recorder = new LegacyLookupTest.Recorder();
		try {
			NativeLoader.setJniExtractor(recorder);
			NativeLoader.loadLibrary(NAME);
			fail("Missing library should fail");
		}
		catch (final IOException expected) {
			assertEquals(NativeLibraryUtil.getPlatformLibraryPaths(CUSTOM), recorder.paths);
		}
		finally {
			NativeLoader.setJniExtractor(original);
		}
		assertEquals(1, calls.get());
		assertEquals(recorder.paths, lookup());
		assertEquals(2, calls.get());
		assertFalse(NativeLibraryUtil.loadNativeLibrary(getClass(), NAME));
		assertEquals(3, calls.get());
		assertFalse(NativeLibraryUtil.loadVersionedNativeLibrary(getClass(), NAME));
		assertEquals(4, calls.get());
	}

	@Test
	public void explicitPolicyNeverRetriesOrReplacesTheDefault() {
		final AtomicInteger calls = new AtomicInteger();
		NativeLibraryUtil.setDefaultPlatformPolicy(p -> {
			calls.incrementAndGet();
			return CUSTOM.resolve(p);
		});
		final PlatformPolicy empty = p -> new Platform[0];
		final LegacyLookupTest.Recorder recorder = new LegacyLookupTest.Recorder();
		assertFalse(NativeLibraryUtil.loadNativeLibrary(empty, recorder, NAME));
		assertEquals(NativeLibraryUtil.getPlatformLibraryPaths(empty), recorder.paths);
		assertFalse(NativeLibraryUtil.loadVersionedNativeLibrary(empty, getClass(), NAME));
		try {
			NativeLoader.loadLibrary(empty, NAME);
			fail("Missing library should fail");
		}
		catch (final IOException expected) {
			assertTrue(expected.getCause() instanceof UnsatisfiedLinkError);
		}
		assertEquals(0, calls.get());
		assertEquals(NativeLibraryUtil.getPlatformLibraryPaths(CUSTOM), lookup());
		assertEquals(1, calls.get());
	}

	@Test
	public void legacyCallerCanPassANullRootWithAnApplicationDefault() {
		NativeLibraryUtil.setDefaultPlatformPolicy(CUSTOM);
		final LegacyLookupTest.Recorder recorder = new LegacyLookupTest.Recorder();
		assertFalse(NativeLibraryUtil.loadNativeLibrary(recorder, NAME, (String) null));
		assertEquals(NativeLibraryUtil.getPlatformLibraryPaths(CUSTOM, "natives/"), recorder.paths);
	}

	@Test
	public void changingTheDefaultDoesNotChangeAnInFlightSearch() throws Exception {
		final List<String> legacy = lookup();
		final CountDownLatch started = new CountDownLatch(1);
		final CountDownLatch resume = new CountDownLatch(1);
		NativeLibraryUtil.setDefaultPlatformPolicy(p -> {
			started.countDown();
			try {
				assertTrue(resume.await(5, TimeUnit.SECONDS));
			}
			catch (final InterruptedException e) {
				throw new AssertionError(e);
			}
			return CUSTOM.resolve(p);
		});
		final FutureTask<List<String>> search = new FutureTask<>(DefaultPlatformPolicyTest::lookup);
		new Thread(search).start();
		try {
			assertTrue(started.await(5, TimeUnit.SECONDS));
			NativeLibraryUtil.setDefaultPlatformPolicy(null);
		}
		finally {
			resume.countDown();
		}
		assertEquals(NativeLibraryUtil.getPlatformLibraryPaths(CUSTOM), search.get(5, TimeUnit.SECONDS));
		assertEquals(legacy, lookup());
	}

	@Test
	public void separateDefiningClassLoadersDoNotShareTheDefault() throws Exception {
		NativeLibraryUtil.setDefaultPlatformPolicy(p -> {
			throw new AssertionError("Default leaked into another loader");
		});
		final URL[] urls = {
			NativeLibraryUtil.class.getProtectionDomain().getCodeSource().getLocation(),
			LoggerFactory.class.getProtectionDomain().getCodeSource().getLocation() };
		try (URLClassLoader loader = new URLClassLoader(urls, null)) {
			final Class<?> isolated = loader.loadClass(NativeLibraryUtil.class.getName());
			assertNotSame(NativeLibraryUtil.class, isolated);
			assertEquals(false, isolated.getMethod("loadNativeLibrary", Class.class,
				String.class).invoke(null, isolated, NAME));
		}
	}
}
