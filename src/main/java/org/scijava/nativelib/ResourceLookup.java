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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Translates ordered targets to classpath directories without probing resources. */
final class ResourceLookup {

	private ResourceLookup() {}

	static List<String> paths(final Platform detected, final PlatformPolicy policy,
		final String... searchPaths)
	{
		Objects.requireNonNull(policy, "policy");
		final List<String> roots = NativeLibraryUtil.searchRoots(searchPaths);
		final List<String> paths = new ArrayList<>();
		if ((policy == PlatformPolicy.STRICT || policy == PlatformPolicy.COMPATIBLE) &&
			!PlatformDetector.supportsLookup(detected.getArchitecture(), detected.getOperatingSystem()))
		{
			if (NativeLibraryUtil.getArchitecture() != NativeLibraryUtil.Architecture.UNKNOWN) {
				for (final String root : roots) {
					paths.add(NativeLibraryUtil.getPlatformLibraryPath(root));
				}
			}
		}
		else {
			// Search every root for a preferred target before trying a less
			// specific directory, even if the latter is in an earlier root.
			for (final String id : identifiers(detected, policy)) {
				for (final String root : roots) {
					paths.add(NativeLibraryUtil.platformPath(root, id));
				}
			}
		}
		return Collections.unmodifiableList(paths);
	}

	private static Set<String> identifiers(final Platform detected, final PlatformPolicy policy) {
		final Platform[] targets = Objects.requireNonNull(policy.resolve(detected),
			"policy returned null").clone();
		final Set<String> ids = new LinkedHashSet<>();
		final Set<String> generic = new LinkedHashSet<>();
		for (final Platform target : targets) {
			final String id = Objects.requireNonNull(target, "null target").getIdentifier()
				.orElseThrow(() -> new IllegalArgumentException("Incomplete target: " + target));
			ids.add(id);
			// Only GNU targets have legacy aliases. Never infer the JVM's ABI
			// from these historical resource names.
			if (id.equals("x86_64-unknown-linux-gnu")) ids.add("linux_64");
			if (id.equals("aarch64-unknown-linux-gnu")) ids.add("linux_arm64");
			generic.add(genericId(target));
		}
		if (targets.length == 0 && !"unknown".equals(detected.getArchitecture()) &&
			!"unknown".equals(detected.getOperatingSystem()))
		{
			generic.add(genericId(detected));
		}
		ids.addAll(generic);
		return ids;
	}

	private static String genericId(final Platform platform) {
		return platform.getArchitecture() + "-any-" + platform.getOperatingSystem() + "-any";
	}
}
