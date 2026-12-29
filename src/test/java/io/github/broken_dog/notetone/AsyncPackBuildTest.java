package io.github.broken_dog.notetone;

import io.github.broken_dog.notetone.instrument.TestInstruments;
import io.github.broken_dog.notetone.pack.ResourcePackBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class AsyncPackBuildTest {
    @TempDir
    Path directory;

    private final Queue<Runnable> workers = new ArrayDeque<>();
    private final LinkedBlockingQueue<Runnable> main = new LinkedBlockingQueue<>();

    private NoteToneRuntime start() throws IOException {
        config("piano");
        return new NoteToneRuntime(directory, "", new TestLog().logger, workers::add, main::add);
    }

    private void config(String instrument) throws IOException {
        Files.writeString(directory.resolve("config.yml"), """
                resource-pack:
                  public-url: https://packs.example.com/%s.zip
                instruments:
                  %s:
                    blocks: []
                """.formatted(instrument, instrument));
    }

    private long temporaryFiles() throws IOException {
        try (var files = Files.list(directory.resolve("resourcepack"))) {
            return files.filter(path -> path.toString().endsWith(".zip.tmp")).count();
        }
    }

    @Test
    void reloadExcludesOtherBuildsUntilMainThreadCommits() throws Exception {
        NoteToneRuntime runtime = start();
        try {
            var original = runtime.currentArtifact();
            config("violin");
            var result = runtime.reload();
            assertFalse(result.isDone());
            var busy = runtime.rebuildPack();
            assertTrue(busy.isDone());
            assertFalse(busy.join().success());
            assertEquals(1, workers.size());

            Thread worker = Thread.startVirtualThread(workers.remove());
            Runnable commit = main.poll(10, TimeUnit.SECONDS);
            assertNotNull(commit);
            worker.join();
            assertFalse(result.isDone());
            var stillBusy = runtime.reload();
            assertTrue(stillBusy.isDone());
            assertFalse(stillBusy.join().success());
            assertNotNull(runtime.registry().get("piano"));
            assertEquals("https://packs.example.com/piano.zip", runtime.packUrl());
            assertSame(original, runtime.currentArtifact());
            assertEquals(1L, temporaryFiles());

            commit.run();
            assertTrue(result.join().success());
            assertNotNull(runtime.registry().get("violin"));
            assertEquals("https://packs.example.com/violin.zip", runtime.packUrl());
            assertEquals(0L, temporaryFiles());

            config("piano");
            var rebuild = runtime.rebuildPack();
            workers.remove().run();
            main.remove().run();
            assertTrue(rebuild.join().success());
            assertNotNull(runtime.registry().get("violin"));
        } finally {
            runtime.shutdown();
        }
    }

    @Test
    void workerFailureReleasesBuildSlotWithoutPublishing() throws Exception {
        NoteToneRuntime runtime = start();
        try {
            var original = runtime.currentArtifact();
            var result = runtime.reload();
            Path folder = original.zipFile().getParent();
            Path saved = Files.move(folder, directory.resolve("backup"));
            Files.writeString(folder, "blocked");
            workers.remove().run();
            main.remove().run();
            assertFalse(result.join().success());
            assertSame(original, runtime.currentArtifact());
            Files.delete(folder);
            Files.move(saved, folder);
            var retry = runtime.rebuildPack();
            workers.remove().run();
            main.remove().run();
            assertTrue(retry.join().success());
        } finally {
            runtime.shutdown();
        }
    }

    @Test
    void failedCommitPreservesOldStateAndAllowsRetry() throws Exception {
        NoteToneRuntime runtime = start();
        try {
            var original = runtime.currentArtifact();
            byte[] bytes = Files.readAllBytes(original.zipFile());
            config("violin");
            var result = runtime.reload();
            workers.remove().run();
            try (var files = Files.list(directory.resolve("resourcepack"))) {
                Files.delete(files.filter(path -> path.toString().endsWith(".zip.tmp")).findFirst().orElseThrow());
            }
            main.remove().run();
            assertFalse(result.join().success());
            assertSame(runtime.currentArtifact(), original);
            assertArrayEquals(bytes, Files.readAllBytes(original.zipFile()));
            assertNotNull(runtime.registry().get("piano"));
            assertEquals("https://packs.example.com/piano.zip", runtime.packUrl());

            var retry = runtime.reload();
            workers.remove().run();
            main.remove().run();
            assertTrue(retry.join().success());
        } finally {
            runtime.shutdown();
        }
    }

    @Test
    void shutdownDiscardsPreparedZipEvenIfSchedulerDropsCallback() throws Exception {
        NoteToneRuntime runtime = start();
        var original = runtime.currentArtifact();
        var result = runtime.rebuildPack();
        workers.remove().run();
        assertEquals(1L, temporaryFiles());
        runtime.shutdown();
        assertEquals(0L, temporaryFiles());
        assertTrue(result.isCompletedExceptionally());
        main.remove().run();
        assertSame(original, runtime.currentArtifact());
        assertFalse(runtime.reload().join().success());
    }

    @Test
    void shutdownBeforeWorkerRunsDoesNotWriteOrPublish() throws Exception {
        NoteToneRuntime runtime = start();
        var original = runtime.currentArtifact();
        var result = runtime.reload();
        runtime.shutdown();
        workers.remove().run();
        main.forEach(Runnable::run);
        assertTrue(result.isCompletedExceptionally());
        assertEquals(0L, temporaryFiles());
        assertSame(original, runtime.currentArtifact());
    }

    @Test
    void prepareKeepsOldZipUntilCommitAndDiscardLeavesItIntact() throws Exception {
        var builder = new ResourcePackBuilder(directory);
        var original = builder.build(List.of());
        byte[] bytes = Files.readAllBytes(original.zipFile());
        Files.writeString(directory.resolve("00.ogg"), "sample");
        var piano = TestInstruments.instrument("piano", 1.0F, directory, 0);
        try (var prepared = builder.prepare(List.of(piano), () -> false)) {
            assertArrayEquals(bytes, Files.readAllBytes(original.zipFile()));
            assertEquals(1L, temporaryFiles());
        }
        assertEquals(0L, temporaryFiles());
        assertArrayEquals(bytes, Files.readAllBytes(original.zipFile()));
        try (var prepared = builder.prepare(List.of(piano), () -> false)) {
            var current = prepared.commit();
            assertEquals(1, current.soundCount());
            assertNotEquals(original.sha1(), current.sha1());
            assertEquals(Files.size(current.zipFile()), current.sizeBytes());
        }
    }
}
