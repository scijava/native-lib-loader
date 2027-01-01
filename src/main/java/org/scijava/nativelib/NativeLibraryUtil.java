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

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This class is a utility for loading native libraries.
 * <p>
 * Native libraries should be packaged into a single jar file, with the
 * following directory and file structure:
 *
 * <pre>
 * natives
 *   linux_32
 *     libxxx[-vvv].so
 *   linux_64
 *     libxxx[-vvv].so
 *   linux_arm
 *     libxxx[-vvv].so
 *   linux_arm64
 *     libxxx[-vvv].so
 *   linux_riscv32
 *     libxxx[-vvv].so
 *   linux_riscv64
 *     libxxx[-vvv].so
 *   osx_32
 *     libxxx[-vvv].dylib
 *   osx_64
 *     libxxx[-vvv].dylib
 *   windows_32
 *     xxx[-vvv].dll
 *   windows_64
 *     xxx[-vvv].dll
 *   aix_32
 *     libxxx[-vvv].so
 *     libxxx[-vvv].a
 *   aix_64
 *     libxxx[-vvv].so
 *     libxxx[-vvv].a
 * </pre>
 * <p>
 * Here "xxx" is the name of the native library and "-vvv" is an optional
 * version number.
 * <p>
 * Current approach is to unpack the native library into a temporary file and
 * load from there.
 *
 * @author Aivar Grislis
 */
public class NativeLibraryUtil {

	public static enum Architecture {
		UNKNOWN, LINUX_32, LINUX_64, LINUX_ARM, LINUX_ARM64, LINUX_RISCV32, LINUX_RISCV64,
		WINDOWS_32, WINDOWS_64, WINDOWS_ARM64,
		OSX_32, OSX_64, OSX_PPC, OSX_ARM64, AIX_32, AIX_64
	}

	private static enum Processor {
		UNKNOWN, INTEL_32, INTEL_64, PPC, PPC_64, ARM, AARCH_64, RISCV_32, RISCV_64
	}

	public static final String DELIM = "/";
	public static final String DEFAULT_SEARCH_PATH = "natives" + DELIM;

	private static Architecture architecture = Architecture.UNKNOWN;
	private static String archStr = null;
	private static volatile PlatformPolicy defaultPlatformPolicy;
	private static final Logger LOGGER = LoggerFactory.getLogger(
		"org.scijava.nativelib.NativeLibraryUtil");

	/**
	 * Determines the underlying hardware platform and architecture.
	 *
	 * @return enumerated architecture value
	 */
	public static Architecture getArchitecture() {
		final String arch = PlatformDetector.property("os.arch").toLowerCase(Locale.ENGLISH);
		final String name = PlatformDetector.property("os.name").toLowerCase(Locale.ENGLISH);
		// Built-in policies may fall back here on platforms not handled by the
		// ABI detector. Missing or denied properties must not authorize a path.
		if (arch.isEmpty() || name.isEmpty()) return Architecture.UNKNOWN;
		if (Architecture.UNKNOWN == architecture) {
			final Processor processor = getProcessor(arch);
			if (Processor.UNKNOWN != processor) {
				if (name.contains("nix") || name.contains("nux")) {
					if (Processor.INTEL_32 == processor) {
						architecture = Architecture.LINUX_32;
					}
					else if (Processor.INTEL_64 == processor) {
						architecture = Architecture.LINUX_64;
					}
					else if (Processor.ARM == processor) {
						architecture = Architecture.LINUX_ARM;
					}
					else if (Processor.AARCH_64 == processor) {
						architecture = Architecture.LINUX_ARM64;
					}
					else if (Processor.RISCV_32 == processor) {
						architecture = Architecture.LINUX_RISCV32;
					}
					else if (Processor.RISCV_64 == processor) {
						architecture = Architecture.LINUX_RISCV64;
					}
				}
				else if (name.contains("aix")) {
					if (Processor.PPC == processor) {
						architecture = Architecture.AIX_32;
					}
					else if (Processor.PPC_64 == processor) {
						architecture = Architecture.AIX_64;
					}
				}
				else if (name.contains("win")) {
					if (Processor.INTEL_32 == processor) {
						architecture = Architecture.WINDOWS_32;
					}
					else if (Processor.INTEL_64 == processor) {
						architecture = Architecture.WINDOWS_64;
					}
					else if (Processor.AARCH_64 == processor) {
						architecture = Architecture.WINDOWS_ARM64;
					}
				}
				else if (name.contains("mac")) {
					if (Processor.INTEL_32 == processor) {
						architecture = Architecture.OSX_32;
					}
					else if (Processor.INTEL_64 == processor) {
						architecture = Architecture.OSX_64;
					}
					else if (Processor.AARCH_64 == processor) {
						architecture = Architecture.OSX_ARM64;
					}
					else if (Processor.PPC == processor) {
						architecture = Architecture.OSX_PPC;
					}
				}
			}
		}
		LOGGER.debug("architecture is " + architecture + " os.name is " + name);
		return architecture;
	}

	/**
	 * Determines what processor is in use.
	 *
	 * @return The processor in use.
	 */
	private static Processor getProcessor(final String arch) {
		Processor processor = Processor.UNKNOWN;
		int bits;


		if (arch.contains("arm")) {
			processor = Processor.ARM;
		}
		else if (arch.contains("aarch64")) {
			processor = Processor.AARCH_64;
		}
		else if (arch.contains("ppc")) {
			bits = 32;
			if (arch.contains("64")) {
				bits = 64;
			}
			processor = (32 == bits) ? Processor.PPC : Processor.PPC_64;
		}
		else if (arch.contains("86") || arch.contains("amd")) {
			bits = 32;
			if (arch.contains("64")) {
				bits = 64;
			}
			processor = (32 == bits) ? Processor.INTEL_32 : Processor.INTEL_64;
		}
		else if (arch.contains("riscv")) {
			bits = 32;
			if (arch.contains("64")) {
				bits = 64;
			}
			processor = (32 == bits) ? Processor.RISCV_32 : Processor.RISCV_64;
		}
		LOGGER.debug("processor is " + processor + " os.arch is " + arch);
		return processor;
	}

	/**
	 * Returns the path to the native library.
	 * 
	 * @param searchPath the path to search for &lt;platform&gt; directory.
	 * 			Pass in <code>null</code> to get default path
	 * 			(natives/&lt;platform&gt;).
	 *
	 * @return path
	 */
	public static String getPlatformLibraryPath(String searchPath) {
		if (archStr == null) {
			final Architecture detected = getArchitecture();
			final String id = detected.name().toLowerCase(Locale.ENGLISH);
			if (detected == Architecture.UNKNOWN) return platformPath(searchPath, id);
			archStr = id;
		}

		return platformPath(searchPath, archStr);
	}

	static String platformPath(final String searchPath, final String identifier) {
		final String root = searchPath == null ? DEFAULT_SEARCH_PATH : searchPath;
		final String fullSearchPath = (root.isEmpty() || root.endsWith(DELIM) ?
			root : root + DELIM) + identifier + DELIM;
		LOGGER.debug("platform specific path is " + fullSearchPath);
		return fullSearchPath;
	}

	/**
	 * Set the resource lookup policy for calls without an explicit policy,
	 * including the classpath fallback of {@link NativeLoader#loadLibrary(String, String...)}.
	 * Set this once at application startup, before initializing plugins. Each
	 * lookup takes a single snapshot. This does not reload native libraries,
	 * affect independently loaded copies of this class, or change the legacy
	 * platform accessors. Shared policies must be thread-safe.
	 *
	 * @param policy application policy, or null to restore original lookup
	 */
	public static void setDefaultPlatformPolicy(final PlatformPolicy policy) {
		defaultPlatformPolicy = policy;
	}

	/**
	 * Lists candidate resource directories without extracting or loading a file.
	 * For each target in policy order, searches all roots for the canonical ID,
	 * then its legacy alias if present. Generic arch-any-os-any paths come last.
	 *
	 * @param policy explicit selection policy, not null
	 * @param searchPaths additional roots after natives/, the JAR root and META-INF/lib/
	 * @return an unmodifiable list of relative directories ending in a slash
	 */
	public static List<String> getPlatformLibraryPaths(final PlatformPolicy policy,
		final String... searchPaths)
	{
		return ResourceLookup.paths(Platform.current(), policy, searchPaths);
	}

	/**
	 * Returns the full file name (without path) of the native library.
	 *
	 * @param libName name of library
	 * @return file name
	 */
	public static String getPlatformLibraryName(final String libName) {
		String name = null;
		switch (getArchitecture()) {
			case AIX_32:
			case AIX_64:
			case LINUX_32:
			case LINUX_64:
			case LINUX_ARM:
			case LINUX_ARM64:
			case LINUX_RISCV32:
			case LINUX_RISCV64:
				name = "lib" + libName + ".so";
				break;
			case WINDOWS_32:
			case WINDOWS_64:
			case WINDOWS_ARM64:
				name = libName + ".dll";
				break;
			case OSX_32:
			case OSX_64:
			case OSX_ARM64:
				name = "lib" + libName + ".dylib";
				break;
			default:
				break;
		}
		LOGGER.debug("native library name " + name);
		return name;
	}

	/**
	 * Returns the Maven-versioned file name of the native library. In order for
	 * this to work Maven needs to save its version number in the jar manifest.
	 * The version of the library-containing jar and the version encoded in the
	 * native library names should agree.
	 *
	 * <pre>
	 * {@code
	 * <build>
	 *   <plugins>
	 *     <plugin>
	 *       <artifactId>maven-jar-plugin</artifactId>
	 *         <inherited>true</inherited> *
	 *         <configuration>
	 *            <archive>
	 *              <manifest>
	 *                <packageName>com.example.package</packageName>
	 *                <addDefaultImplementationEntries>true</addDefaultImplementationEntries> *
	 *              </manifest>
	 *           </archive>
	 *         </configuration>
	 *     </plugin>
	 *   </plugins>
	 * </build>
	 *
	 * * = necessary to save version information in manifest
	 * }
	 * </pre>
	 *
	 * @param libraryJarClass any class within the library-containing jar
	 * @param libName name of library
	 * @return The Maven-versioned file name of the native library.
	 */
	public static String getVersionedLibraryName(final Class<?> libraryJarClass,
		String libName)
	{
		final String version =
			libraryJarClass.getPackage().getImplementationVersion();
		if (null != version && version.length() > 0) {
			libName += "-" + version;
		}
		return libName;
	}

	/**
	 * Loads the native library. Picks up the version number to specify from the
	 * library-containing jar.
	 *
	 * @param libraryJarClass any class within the library-containing jar
	 * @param libName name of library
	 * @return whether or not successful
	 */
	public static boolean loadVersionedNativeLibrary(
		final Class<?> libraryJarClass, String libName)
	{
		// append version information to native library name
		libName = getVersionedLibraryName(libraryJarClass, libName);

		return loadNativeLibrary(libraryJarClass, libName);
	}

	/**
	 * Load a resource using the package implementation version, if present.
	 *
	 * @param policy explicit resource policy, not null
	 * @param libraryJarClass class providing the version and class loader
	 * @param libName unversioned library name
	 * @return whether the versioned lookup succeeded
	 */
	public static boolean loadVersionedNativeLibrary(final PlatformPolicy policy,
		final Class<?> libraryJarClass, final String libName)
	{
		return loadFromClass(Objects.requireNonNull(policy, "policy"), libraryJarClass,
			getVersionedLibraryName(libraryJarClass, libName));
	}

	/**
	 * Load a classpath resource directly, without trying the system library path.
	 * Only a null return from the extractor advances to the next directory.
	 *
	 * @param policy explicit resource policy, not null
	 * @param jniExtractor the extractor to use
	 * @param libName platform-independent library name
	 * @param searchPaths additional classpath roots
	 * @return false if absent, extraction failed or the library could not link
	 * @see #getPlatformLibraryPaths(PlatformPolicy, String...)
	 */
	public static boolean loadNativeLibrary(final PlatformPolicy policy,
		final JniExtractor jniExtractor, final String libName, final String... searchPaths)
	{
		return loadResource(Objects.requireNonNull(policy, "policy"), jniExtractor,
			libName, searchPaths);
	}

	/**
	 * Loads the native library.
	 *
	 * @param jniExtractor the extractor to use
	 * @param libName name of library
	 * @param searchPaths a list of additional paths to search for the library
	 * @return whether or not successful
	 */
	public static boolean loadNativeLibrary(final JniExtractor jniExtractor,
		final String libName, final String... searchPaths)
	{
		return loadResource(null, jniExtractor, libName, searchPaths);
	}

	// A null internal policy identifies calls through the original signatures.
	private static boolean loadResource(final PlatformPolicy policy, final JniExtractor jniExtractor,
		final String libName, final String... searchPaths)
	{
		final PlatformPolicy selected = policy != null ? policy : defaultPlatformPolicy;
		if (selected != null) {
			return loadFromPaths(jniExtractor, libName,
				getPlatformLibraryPaths(selected, searchPaths).iterator());
		}
		if (Architecture.UNKNOWN == getArchitecture()) {
			LOGGER.warn("No native library available for this platform.");
			return false;
		}
		// Resolve each legacy path only when the extractor needs it.
		return loadFromPaths(jniExtractor, libName, searchRoots(searchPaths).stream()
			.map(NativeLibraryUtil::getPlatformLibraryPath).iterator());
	}

	static List<String> searchRoots(final String[] searchPaths) {
		final List<String> roots = new ArrayList<>();
		roots.add(DEFAULT_SEARCH_PATH);
		// Older versions searched the JAR root but documented META-INF/lib.
		roots.add("");
		roots.add("META-INF/lib");
		if (searchPaths != null) Collections.addAll(roots, searchPaths);
		return roots;
	}

	private static boolean loadFromPaths(final JniExtractor extractor,
		final String libName, final Iterator<String> paths)
	{
		try {
			while (paths.hasNext()) {
				final File extracted = extractor.extractJni(paths.next(), libName);
				if (extracted != null) {
					System.load(extracted.getAbsolutePath());
					return true;
				}
			}
		}
		catch (final UnsatisfiedLinkError e) {
			LOGGER.debug("Problem with library", e);
		}
		catch (final IOException e) {
			LOGGER.debug("Problem with extracting the library", e);
		}
		return false;
	}

	/**
	 * Loads the native library.
	 *
	 * @param libraryJarClass any class within the library-containing jar
	 * @param libName name of library
	 * @return whether or not successful
	 */
	@Deprecated
	public static boolean loadNativeLibrary(final Class<?> libraryJarClass,
		final String libName)
	{
		return loadFromClass(null, libraryJarClass, libName);
	}

	private static boolean loadFromClass(final PlatformPolicy policy,
		final Class<?> libraryJarClass, final String libName)
	{
		try {
			return loadResource(policy, new DefaultJniExtractor(libraryJarClass), libName);
		}
		catch (final IOException e) {
			LOGGER.debug("IOException creating DefaultJniExtractor", e);
		}
		return false;
	}
}
