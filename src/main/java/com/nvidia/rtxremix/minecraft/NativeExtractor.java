/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * Extracts the bundled native payload (remix-sdk, rtx.conf, the runtime
 * textures, and other directories such as rtx-remix/mods/minecraft-logic) from
 * the mod JAR to the game directory on first launch, version change, or missing
 * runtime.
 *
 * <p>Mirrors the runtime layout produced by the installer so existing native
 * path resolution works unchanged. The runtime textures land in
 * {@code textures/}, where {@code SkyRenderer} loads them, so a JAR that a
 * launcher drops into {@code mods/} needs nothing beside it.
 */
public final class NativeExtractor {

    private static final Logger LOGGER = LoggerFactory.getLogger(NativeExtractor.class);
    private static final String JAR_NATIVE_ROOT = "native";
    private static final String VERSION_MARKER = ".rtx-remix-version";
    private static final String RTX_CONF = "rtx.conf";
    private static final String TEXTURES_DIR = "textures";
    /** Textures an earlier release shipped and this one no longer loads. */
    private static final String[] OBSOLETE_RUNTIME_TEXTURES = {"water_normals_flipbook.dds"};

    /** Deletes a retired SDK on a daemon thread, off the mod-init path. */
    private static final Executor RETIRED_SDK_CLEANUP = task -> {
        Thread cleanup = new Thread(task, "NativeExtractor-cleanup");
        cleanup.setDaemon(true);
        cleanup.start();
    };

    private NativeExtractor() {}

    /**
     * Maps Java's os.arch property to the SDK subdirectory in the JAR.
     * aarch64 -> remix-sdk-arm64; anything else (amd64, x86_64, etc.) -> remix-sdk-win64.
     */
    static String detectPlatformSdkDir(String osArch) {
        return "aarch64".equals(osArch) ? "remix-sdk-arm64" : "remix-sdk-win64";
    }

    /**
     * Composes the version marker written to .rtx-remix-version.
     * Format: "{modVersion}|{archDir}" so both version bumps AND arch changes
     * invalidate the marker, triggering re-extraction.
     */
    static String buildMarker(String modVersion, String archDir) {
        return modVersion + "|" + archDir;
    }

    /** Compares two markers for byte equality, treating a missing marker as unequal. */
    static boolean markerMatches(String a, String b) {
        return a != null && a.equals(b);
    }

    /**
     * Checks whether the JAR's native/ directory contains the subdirectory
     * for the host's architecture. Used to detect single-platform JARs
     * loaded on a machine of the other architecture.
     */
    static boolean archSubdirPresent(Set<String> jarArchDirs, String detectedDir) {
        return jarArchDirs.contains(detectedDir);
    }

    /**
     * Extracts the bundled native/runtime payload if the version marker is
     * absent or stale, or the runtime is missing. Safe to call early in mod init:
     * uses only Fabric Loader APIs.
     *
     * <p>Non-SDK directories other than {@code textures/}, such as the
     * {@code rtx-remix/} gameplay conf payload, are copied into the game
     * directory but never over a file that already exists. The mod version
     * string embeds a build timestamp and git hash, so every new build makes
     * the marker stale;
     * overwriting would mean each new build silently reverted an
     * author's tuned profiles. New files still land, so profiles added by a
     * release reach existing installs. The cost is that an edit to a shipped
     * profile is not pushed to a player who already has that file; deleting
     * the file restores its shipped default on the next launch.
     *
     * <p>The SDK and {@code rtx.conf} are first built in
     * {@code remix-sdk.staging/} and {@code rtx.conf.staging}, then moved over
     * their live paths. This avoids constructing the live SDK file-by-file, but
     * the multi-path update is not a rollback transaction. Those two are
     * mod-owned and are always replaced.
     * The live {@code remix-sdk/} is retired by rename to
     * {@code remix-sdk.old-<nanoTime>/} rather than deleted in-place, allowing
     * replacement even when a file is locked. Retired copies are cleaned up
     * best-effort; stragglers are retried by the next launch's startup scan.
     *
     * <p>The runtime textures are mod-owned too, but share {@code textures/}
     * with whatever else is there, so each shipped file replaces only its own
     * live copy, through a staging file beside it. A texture an earlier release
     * shipped and this one has retired is removed by its exact path on every
     * launch until that succeeds.
     *
     * <p>A current marker skips the SDK copy only while {@code remix-sdk/d3d9.dll}
     * is present. Missing author-owned files, {@code rtx.conf}, and runtime
     * textures are restored on every launch without overwriting existing files.
     * Recovering a small conf must not drag the whole SDK payload with it.
     *
     * <p>The version marker is written only after the copy and both staged
     * moves succeed. A failure before that point leaves the marker stale so the
     * next launch retries extraction. Auxiliary directories may already be
     * partially updated, and a failed SDK swap can leave the live SDK path
     * absent; callers must not rely on rollback to the prior payload.
     *
     * @return false when extraction failed with an error this launch, so the
     *         caller can say why the runtime is missing
     */
    public static boolean extractIfNeeded() {
        try {
            ModContainer container = FabricLoader.getInstance()
                    .getModContainer(RtxRemixCommonMod.MOD_ID)
                    .orElse(null);
            if (container == null) {
                LOGGER.warn("Cannot find own mod container, skipping native extraction");
                return true;
            }
            extractIfNeeded(
                    container.getRootPaths().get(0).resolve(JAR_NATIVE_ROOT),
                    FabricLoader.getInstance().getGameDir(),
                    container.getMetadata().getVersion().getFriendlyString(),
                    detectPlatformSdkDir(System.getProperty("os.arch")),
                    RETIRED_SDK_CLEANUP);
            return true;
        } catch (Exception e) {
            LOGGER.error("Native extraction failed; the mod may not function correctly. "
                    + "Relaunch to retry the staged payload update.", e);
            return false;
        }
    }

    /**
     * As {@link #extractIfNeeded()}, deleting a retired {@code remix-sdk/}
     * through {@code retiredSdkCleanup}.
     */
    static void extractIfNeeded(Path nativeRoot, Path gameDir, String modVersion, String archDir,
                                Executor retiredSdkCleanup) throws IOException {
        String expectedMarker = buildMarker(modVersion, archDir);
        Path versionFile = gameDir.resolve(VERSION_MARKER);
        Path remixSdkDir = gameDir.resolve("remix-sdk");

        // Reclaim retired SDKs even when the current payload needs no repair.
        cleanupRetiredSdkDirs(gameDir);
        if (!Files.isDirectory(nativeRoot)) {
            LOGGER.warn("No native/ directory in mod JAR, skipping extraction");
            return;
        }

        AtomicInteger fileCount = new AtomicInteger();
        AtomicLong totalBytes = new AtomicLong();
        AtomicInteger keptCount = new AtomicInteger();
        if (Files.exists(versionFile)) {
            String existing = Files.readString(versionFile).strip();
            if (markerMatches(existing, expectedMarker)) {
                if (Files.isRegularFile(remixSdkDir.resolve("d3d9.dll"))) {
                    removeObsoleteTextures(gameDir);
                    if (restoreMissingRtxConf(nativeRoot, gameDir)) {
                        LOGGER.info("Restored mod-owned {} after it was deleted since the last extraction",
                                RTX_CONF);
                    }
                    extractTextures(nativeRoot, gameDir, true, fileCount, totalBytes);
                    extractAuthorPayload(nativeRoot, gameDir, fileCount, totalBytes, keptCount);
                    LOGGER.info("Native runtime {} already extracted; restored {} missing payload file(s)",
                            expectedMarker, fileCount.get());
                    return;
                }
                LOGGER.info("Native runtime {} is missing, re-extracting natives", expectedMarker);
            } else {
                LOGGER.info("Marker changed ({} -> {}), re-extracting natives", existing, expectedMarker);
            }
        }

        // Single-platform JARs must fail before changing the live payload when
        // their SDK does not match the host architecture.
        Set<String> jarArchDirs;
        try (var scanStream = Files.list(nativeRoot)) {
            jarArchDirs = scanStream
                    .filter(Files::isDirectory)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.startsWith("remix-sdk-"))
                    .collect(Collectors.toSet());
        }

        if (!archSubdirPresent(jarArchDirs, archDir)) {
            LOGGER.error(
                    "This JAR contains SDK binaries for {} but the current "
                    + "machine requires {}. This is a single-platform JAR "
                    + "built for a different architecture. Use a dual-platform "
                    + "or matching single-platform JAR instead.",
                    jarArchDirs, archDir);
            return;  // No marker written; mod init will fail loudly later.
        }

        Path sdkStaging = gameDir.resolve("remix-sdk.staging");
        Path rtxConfFile = gameDir.resolve(RTX_CONF);
        Path rtxConfStaging = gameDir.resolve(RTX_CONF + ".staging");

        // Clean any leftover staging from a previously-interrupted run.
        if (Files.exists(sdkStaging)) deleteRecursively(sdkStaging);
        Files.deleteIfExists(rtxConfStaging);

        // Mod-owned files stage first and replace their live copies only once
        // every copy succeeds. Author-owned directories are repaired in place.
        try (var topStream = Files.list(nativeRoot)) {
            for (Path entry : (Iterable<Path>) topStream::iterator) {
                String name = entry.getFileName().toString();
                if (Files.isDirectory(entry)) {
                    if (name.equals(archDir)) {
                        extractTree(entry, sdkStaging, fileCount, totalBytes);
                    }
                } else if (RTX_CONF.equals(name)) {
                    Files.copy(entry, rtxConfStaging, StandardCopyOption.REPLACE_EXISTING);
                    fileCount.incrementAndGet();
                    totalBytes.addAndGet(Files.size(entry));
                } else {
                    Path target = gameDir.resolve(name);
                    Files.createDirectories(target.getParent() != null ? target.getParent() : gameDir);
                    Files.copy(entry, target, StandardCopyOption.REPLACE_EXISTING);
                    fileCount.incrementAndGet();
                    totalBytes.addAndGet(Files.size(entry));
                }
            }
        }
        removeObsoleteTextures(gameDir);
        extractTextures(nativeRoot, gameDir, false, fileCount, totalBytes);
        extractAuthorPayload(nativeRoot, gameDir, fileCount, totalBytes, keptCount);

        // Commit: swap staging into place. If either move fails we abort
        // without writing the marker, so next run re-extracts.
        retireAndSwap(remixSdkDir, sdkStaging, retiredSdkCleanup);

        if (Files.exists(rtxConfStaging)) {
            // This single-file replacement is the closest to atomic we get
            // on Windows (ReplaceFileW underneath).
            retrying("Moving " + rtxConfStaging + " to " + rtxConfFile,
                    () -> moveReplacing(rtxConfStaging, rtxConfFile),
                    Thread::sleep, RENAME_RETRY_DELAYS_MS);
        }

        Files.writeString(versionFile, expectedMarker);
        LOGGER.info("Extracted {} files ({} MB) for {} to {}{}",
                fileCount.get(),
                totalBytes.get() / (1024 * 1024),
                expectedMarker,
                gameDir.toAbsolutePath(),
                keptCount.get() > 0
                        ? " (kept " + keptCount.get() + " existing file(s); delete one to restore its shipped default)"
                        : "");
    }

    private static void extractAuthorPayload(Path nativeRoot, Path gameDir, AtomicInteger fileCount,
                                             AtomicLong totalBytes, AtomicInteger keptCount) throws IOException {
        try (var topStream = Files.list(nativeRoot)) {
            for (Path entry : (Iterable<Path>) topStream::iterator) {
                String name = entry.getFileName().toString();
                if (Files.isDirectory(entry) && !name.startsWith("remix-sdk-") && !TEXTURES_DIR.equals(name)) {
                    extractTree(entry, gameDir.resolve(name), fileCount, totalBytes, keptCount);
                }
            }
        }
    }

    /** Removes the retired textures by exact path; anything else in the folder stays. */
    private static void removeObsoleteTextures(Path gameDir) {
        for (String name : OBSOLETE_RUNTIME_TEXTURES) {
            Path obsolete = gameDir.resolve(TEXTURES_DIR).resolve(name);
            try {
                if (Files.deleteIfExists(obsolete)) {
                    LOGGER.info("Removed obsolete mod-owned runtime texture {}", obsolete);
                }
            } catch (IOException e) {
                LOGGER.warn("Could not remove obsolete runtime texture {}; will retry next launch", obsolete, e);
            }
        }
    }

    /**
     * Writes the runtime textures the JAR ships into {@code <gameDir>/textures/}.
     * With {@code onlyMissing} every shipped texture without a live copy is
     * written; without it every shipped texture replaces its live copy. Other
     * files in the folder are never touched.
     */
    private static void extractTextures(Path nativeRoot, Path gameDir, boolean onlyMissing,
                                        AtomicInteger fileCount, AtomicLong totalBytes) throws IOException {
        Path bundled = nativeRoot.resolve(TEXTURES_DIR);
        if (!Files.isDirectory(bundled)) {
            return;
        }
        Path texturesDir = gameDir.resolve(TEXTURES_DIR);
        try (var stream = Files.list(bundled)) {
            for (Path texture : (Iterable<Path>) stream::iterator) {
                String name = texture.getFileName().toString();
                Path live = texturesDir.resolve(name);
                if (!Files.isRegularFile(texture) || (onlyMissing && Files.exists(live))) {
                    continue;
                }
                // Through a staging file, so an interrupted copy never leaves a
                // truncated texture that a matching marker would then keep.
                Files.createDirectories(texturesDir);
                writeThroughStaging(texture, live, Files::newInputStream, Thread::sleep);
                fileCount.incrementAndGet();
                totalBytes.addAndGet(Files.size(live));
            }
        }
    }

    /**
     * Copies the bundled {@code rtx.conf} into {@code gameDir} when the live
     * copy is gone.
     *
     * <p>Unlike the author-owned {@code rtx-remix/} payload, an absent
     * {@code rtx.conf} carries no intent: it is mod-owned, so the only way to
     * change it is to edit it, and deleting it asks for the shipped default
     * back. Restoring is therefore safe, and an existing file is never touched.
     * That is also why the copy goes through a staging file: a truncated conf
     * exists, so no later launch would restore it.
     *
     * @param nativeRoot the JAR's {@code native/} root, which need not exist
     * @param gameDir    the Minecraft game directory
     * @return true when a file was written, false when the live conf was
     *         already present or the JAR carries no bundled conf
     * @throws IOException if the copy fails
     */
    static boolean restoreMissingRtxConf(Path nativeRoot, Path gameDir) throws IOException {
        Path liveConf = gameDir.resolve(RTX_CONF);
        if (Files.exists(liveConf)) {
            return false;
        }
        Path bundledConf = nativeRoot.resolve(RTX_CONF);
        if (!Files.isRegularFile(bundledConf)) {
            return false;
        }
        writeThroughStaging(bundledConf, liveConf, Files::newInputStream, Thread::sleep);
        return true;
    }

    /** Opens a bundled file for copying; tests substitute one whose stream fails partway. */
    @FunctionalInterface
    interface FileOpener {
        InputStream open(Path file) throws IOException;
    }

    /**
     * Writes the bundled {@code file} to {@code target} through a staging file beside it, so
     * the live path keeps its previous content until the whole copy exists (upstream #103,
     * #122). The copy is flushed to disk before the move: after a power loss the move could
     * otherwise be on disk without the bytes it moved. A failed write removes the staging file
     * and nothing else.
     */
    static void writeThroughStaging(Path file, Path target, FileOpener opener, Sleeper sleeper)
            throws IOException {
        Path staging = target.resolveSibling(target.getFileName() + ".staging");
        try {
            try (InputStream in = opener.open(file);
                 FileChannel out = FileChannel.open(staging, StandardOpenOption.CREATE,
                         StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                OutputStream bytes = Channels.newOutputStream(out);
                in.transferTo(bytes);
                out.force(true);
            }
            retrying("Moving " + staging + " to " + target, () -> moveReplacing(staging, target),
                    sleeper, RENAME_RETRY_DELAYS_MS);
        } catch (IOException e) {
            try {
                // One entry, never a tree: a folder holding this name is the author's.
                Files.deleteIfExists(staging);
            } catch (IOException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
    }

    /** Replaces {@code target} with {@code source}, in one step where the file system can. */
    static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void extractTree(Path src, Path dst, AtomicInteger fileCount, AtomicLong totalBytes) throws IOException {
        extractTree(src, dst, fileCount, totalBytes, null);
    }

    /**
     * Copies the {@code src} tree onto {@code dst}.
     *
     * <p>When {@code keptCount} is null every file is written, which is what
     * the SDK staging directory wants: the mod owns it outright. When
     * {@code keptCount} is non-null, a file that already exists at the target
     * is left untouched and counted instead. That mode is for payloads the
     * player or a lighting author is expected to edit in place, where losing
     * their work to a version bump is far worse than shipping a stale default.
     * New files still arrive normally, so added profiles reach existing
     * installs; only edits to files that are already there are preserved.</p>
     */
    static void extractTree(Path src, Path dst, AtomicInteger fileCount, AtomicLong totalBytes,
                            AtomicInteger keptCount) throws IOException {
        Files.createDirectories(dst);
        Files.walkFileTree(src, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path rel = src.relativize(dir);
                if (!rel.toString().isEmpty()) {
                    Files.createDirectories(dst.resolve(rel.toString()));
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path rel = src.relativize(file);
                Path target = dst.resolve(rel.toString());
                if (keptCount != null && Files.exists(target)) {
                    keptCount.incrementAndGet();
                    return FileVisitResult.CONTINUE;
                }
                Files.createDirectories(target.getParent());
                if (keptCount != null) {
                    // Kept forever once there, so it must arrive whole: a partial file would
                    // stand as an author's edit.
                    writeThroughStaging(file, target, Files::newInputStream, Thread::sleep);
                } else {
                    try (InputStream in = Files.newInputStream(file)) {
                        Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
                fileCount.incrementAndGet();
                totalBytes.addAndGet(attrs.size());
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /**
     * Replaces the live {@code remix-sdk/} with {@code remix-sdk.staging/}.
     * The live dir is retired by rename to {@code remix-sdk.old-<nanoTime>/}
     * before the staging is moved in, because deleting a directory that holds
     * a file another process still has open fails outright, while a rename
     * can succeed once that process lets go. The retired copy is then deleted
     * through {@code cleanup}; any failure there is picked up by
     * {@link #cleanupRetiredSdkDirs} on a later launch. This helper does not
     * provide rollback: cleanup starts before the staged move, so a move
     * failure can leave no live SDK directory.
     *
     * <p>Both renames retry through {@link #retrying}. Windows refuses to
     * rename a directory while any file inside it is open without delete
     * sharing, and an antivirus scanner opens every DLL the extraction has
     * just written, so on a first launch the swap often fails for a few
     * seconds and then succeeds.
     */
    private static void retireAndSwap(Path remixSdkDir, Path sdkStaging, Executor cleanup) throws IOException {
        if (Files.exists(remixSdkDir)) {
            Path retired = remixSdkDir.resolveSibling(
                    remixSdkDir.getFileName() + ".old-" + System.nanoTime());
            retrying("Retiring " + remixSdkDir, () -> Files.move(remixSdkDir, retired),
                    Thread::sleep, RENAME_RETRY_DELAYS_MS);
            cleanup.execute(() -> deleteQuietly(retired));
        }
        retrying("Moving " + sdkStaging + " to " + remixSdkDir, () -> Files.move(sdkStaging, remixSdkDir),
                Thread::sleep, RENAME_RETRY_DELAYS_MS);
    }

    /**
     * Waits before each retry of a rename the extraction commits with, about
     * ten seconds in all. Antivirus scans of a freshly written runtime finish
     * well inside that, and a mod init that waits longer looks hung.
     */
    static final long[] RENAME_RETRY_DELAYS_MS = {50, 100, 200, 400, 800, 1000, 1500, 2000, 2000, 2000};

    /** A file-system step that {@link #retrying} can repeat. */
    @FunctionalInterface
    interface FileOperation {
        void run() throws IOException;
    }

    /** The wait between attempts; tests substitute one that records instead of sleeping. */
    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    /**
     * Runs {@code operation}, retrying after each delay in {@code delaysMs}
     * while it fails with an error another process's open handle can cause.
     * A missing source or an occupied destination will not clear by waiting,
     * so those are thrown at once, as is the last failure once the delays run
     * out. An interrupt stops the retries and rethrows the failure.
     */
    static void retrying(String description, FileOperation operation, Sleeper sleeper, long[] delaysMs)
            throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                operation.run();
                if (attempt > 0) {
                    LOGGER.info("{} succeeded after {} retr{}", description, attempt, attempt == 1 ? "y" : "ies");
                }
                return;
            } catch (NoSuchFileException | FileAlreadyExistsException e) {
                throw e;
            } catch (IOException e) {
                if (attempt >= delaysMs.length) {
                    throw e;
                }
                if (attempt == 0) {
                    LOGGER.warn("{} failed ({}); retrying for up to {} s, since another program, "
                                    + "usually an antivirus scan, may still have the new files open",
                            description, e, (totalMillis(delaysMs) + 999) / 1000);
                }
                try {
                    sleeper.sleep(delaysMs[attempt]);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    e.addSuppressed(interrupted);
                    throw e;
                }
            }
        }
    }

    private static long totalMillis(long[] delaysMs) {
        long total = 0;
        for (long delay : delaysMs) {
            total += delay;
        }
        return total;
    }

    /**
     * Best-effort scan for {@code remix-sdk.old-*} dirs left behind by prior
     * runs and quietly delete any that are now unlocked. Failures are
     * intentionally swallowed: if a file is still locked this run, the next
     * run picks the same straggler up again.
     */
    private static void cleanupRetiredSdkDirs(Path gameDir) {
        try (var stream = Files.list(gameDir)) {
            stream
                    .filter(Files::isDirectory)
                    .filter(p -> p.getFileName().toString().startsWith("remix-sdk.old-"))
                    .forEach(NativeExtractor::deleteQuietly);
        } catch (IOException ignored) {
            // Listing the gameDir failed; very unusual, so skip cleanup this run.
        }
    }

    private static void deleteQuietly(Path root) {
        try {
            deleteRecursively(root);
        } catch (Exception e) {
            // Locked file or transient FS error; will retry on next launch.
            LOGGER.debug("Could not fully delete {}: {}", root, e.toString());
        }
    }
}
