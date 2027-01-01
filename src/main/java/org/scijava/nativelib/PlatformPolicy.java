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

/**
 * Selects concrete resource targets, not directory names. The loader expands
 * legacy aliases and wildcard paths separately. Only authorize targets that
 * are safe to load: finding a file does not establish ABI compatibility.
 * Built-in policies retain legacy lookup outside supported Linux targets.
 */
@FunctionalInterface
public interface PlatformPolicy {

	/** Do not guess an unresolved Linux environment. */
	PlatformPolicy STRICT = new StrictPlatformPolicy();

	/** Assume GNU on supported Linux targets only when ABI evidence is absent. */
	PlatformPolicy COMPATIBLE = new CompatiblePlatformPolicy();

	/**
	 * @param detected the runtime before applying defaults
	 * @return complete targets in search order, never null. An empty array
	 *         leaves only explicitly generic resources for the detected CPU/OS.
	 */
	Platform[] resolve(Platform detected);
}

final class StrictPlatformPolicy implements PlatformPolicy {
	@Override
	public Platform[] resolve(final Platform detected) {
		return detected.getIdentifier().isPresent() ? new Platform[] { detected } :
			new Platform[0];
	}
}

final class CompatiblePlatformPolicy implements PlatformPolicy {
	@Override
	public Platform[] resolve(final Platform detected) {
		if (!detected.getEnvironment().isPresent() && !detected.hasEnvironmentConflict() &&
			PlatformDetector.supportsLookup(detected.getArchitecture(), detected.getOperatingSystem()))
		{
			return new Platform[] { detected.withEnvironment("gnu") };
		}
		return STRICT.resolve(detected);
	}
}
