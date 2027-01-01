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
import java.net.URL;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ExtractionIdentityTest {

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private File resource(final String name, final int marker) throws IOException {
		final File file = temp.newFile(name);
		Files.write(file.toPath(), new byte[] { (byte) marker });
		return file;
	}

	@Test
	public void repeatedExtractionNeverRewritesAPublishedFile() throws IOException {
		final BaseJniExtractor extractor = new DefaultJniExtractor(getClass());
		final File dir = extractor.getJniDir();
		final File source = resource("legacy", 1);
		final URL url = source.toURI().toURL();
		final File first = extractor.extractResource(dir, url, "libexample.so");
		Files.delete(source.toPath()); // Reuse must not re-open the resource.
		assertEquals(first, extractor.extractResource(dir, url, "libexample.so"));
		final URL other = resource("canonical", 2).toURI().toURL();
		try {
			extractor.extractResource(dir, other, "libexample.so");
			fail("Cannot replace a possibly mapped library");
		}
		catch (final IOException expected) {
			assertArrayEquals(new byte[] { 1 }, Files.readAllBytes(first.toPath()));
		}
		final BaseJniExtractor separate = new DefaultJniExtractor(getClass());
		final File second = separate.extractResource(separate.getJniDir(), other, "libexample.so");
		assertArrayEquals(new byte[] { 2 }, Files.readAllBytes(second.toPath()));
	}

	@Test
	public void failedCopyDoesNotPublishOrReserveTheName() throws IOException {
		final BaseJniExtractor extractor = new DefaultJniExtractor(getClass());
		final File dir = extractor.getJniDir();
		final URL missing = new File(temp.getRoot(), "absent").toURI().toURL();
		try {
			extractor.extractResource(dir, missing, "libexample.so");
			fail("Resource does not exist");
		}
		catch (final IOException expected) {
			assertArrayEquals(new String[0], dir.list());
		}
		assertTrue(extractor.extractResource(dir, resource("ok", 3).toURI().toURL(),
			"libexample.so").isFile());
	}

	@Test
	public void concurrentRequestsAgreeOnOneSourcePerOutput() throws Exception {
		final BaseJniExtractor extractor = new DefaultJniExtractor(getClass());
		final URL[] urls = { resource("legacy", 0).toURI().toURL(),
			resource("canonical", 1).toURI().toURL() };
		final CountDownLatch start = new CountDownLatch(1);
		final ExecutorService workers = Executors.newFixedThreadPool(4);
		try {
			final java.util.List<Future<File>> results = new java.util.ArrayList<>();
			for (int i = 0; i < 4; i++) {
				final URL url = urls[i % 2];
				results.add(workers.submit(() -> {
					start.await();
					return extractor.extractResource(extractor.getJniDir(), url, "libexample.so");
				}));
			}
			start.countDown();
			int successes = 0;
			for (int i = 0; i < results.size(); i++) {
				try {
					final File file = results.get(i).get(5, TimeUnit.SECONDS);
					assertArrayEquals(new byte[] { (byte) (i % 2) }, Files.readAllBytes(file.toPath()));
					successes++;
				}
				catch (final ExecutionException e) {
					assertTrue(e.getCause() instanceof IOException);
				}
			}
			assertEquals(2, successes);
		}
		finally {
			workers.shutdownNow();
		}
	}
}
