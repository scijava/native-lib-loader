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

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * An immutable runtime description or a concrete JNI resource target. Unlike
 * {@link NativeLibraryUtil.Architecture}, target names are not a closed list.
 * The literal vendor {@code unknown} is conventional, not a wildcard.
 */
public final class Platform {

	private static final Pattern FIELD = Pattern.compile("[a-zA-Z0-9_]+");
	private final String architecture;
	private final String vendor;
	private final String os;
	private final String environment;
	private final boolean conflict;

	private Platform(final String architecture, final String vendor,
		final String os, final String environment, final boolean conflict)
	{
		this.architecture = architecture;
		this.vendor = vendor;
		this.os = os;
		this.environment = environment;
		this.conflict = conflict;
	}

	/** Detect the runtime without applying a policy or assuming a default ABI. */
	public static Platform current() {
		return PlatformDetector.current();
	}

	/**
	 * Create a concrete target. Fields contain only ASCII letters, digits and
	 * underscores. The resource wildcard {@code any} is not a target value.
	 */
	public static Platform of(final String arch, final String vendor,
		final String os, final String environment)
	{
		return new Platform(field(arch, false), field(vendor, true),
			field(os, false), field(environment, false), false);
	}

	/** Parse a four-part ID such as {@code x86_64-unknown-linux-musl}. */
	public static Platform parse(final String identifier) {
		final String[] parts = identifier.split("-", -1);
		if (parts.length != 4) {
			throw new IllegalArgumentException("Expected arch-vendor-os-environment");
		}
		return of(parts[0], parts[1], parts[2], parts[3]);
	}

	// Only the detector may produce an incomplete target.
	static Platform detected(final String arch, final String os,
		final String environment, final boolean conflict)
	{
		return new Platform(arch, "unknown", os, environment, conflict);
	}

	private static String field(final String value, final boolean vendor) {
		if (!FIELD.matcher(value).matches() || "any".equalsIgnoreCase(value) ||
			(!vendor && "unknown".equalsIgnoreCase(value)))
		{
			throw new IllegalArgumentException("Invalid target component: " + value);
		}
		return value.toLowerCase(Locale.ROOT);
	}

	/** @return the architecture, or {@code unknown} if not recognized */
	public String getArchitecture() { return architecture; }

	/** @return the target vendor, not the vendor of the JVM */
	public String getVendor() { return vendor; }

	/** @return the operating system, or {@code unknown} if not recognized */
	public String getOperatingSystem() { return os; }

	/** @return the ABI environment, absent if missing or conflicting */
	public Optional<String> getEnvironment() { return Optional.ofNullable(environment); }

	/** @return whether the runtime evidence disagreed about the environment */
	public boolean hasEnvironmentConflict() { return conflict; }

	/** @return the canonical identifier, absent for incomplete runtime information */
	public Optional<String> getIdentifier() {
		if (environment == null || "unknown".equals(architecture) || "unknown".equals(os)) {
			return Optional.empty();
		}
		return Optional.of(architecture + "-" + vendor + "-" + os + "-" + environment);
	}

	/** Return a copy with an explicitly selected environment, resolving any conflict. */
	public Platform withEnvironment(final String value) {
		return new Platform(architecture, vendor, os, field(value, false), false);
	}

	@Override
	public boolean equals(final Object obj) {
		if (!(obj instanceof Platform)) return false;
		final Platform other = (Platform) obj;
		return architecture.equals(other.architecture) && vendor.equals(other.vendor) &&
			os.equals(other.os) && Objects.equals(environment, other.environment) &&
			conflict == other.conflict;
	}

	@Override
	public int hashCode() {
		return Objects.hash(architecture, vendor, os, environment, conflict);
	}

	@Override
	public String toString() {
		return getIdentifier().orElse(architecture + "-" + vendor + "-" + os +
			(conflict ? " (conflicting ABI)" : " (incomplete)"));
	}
}
