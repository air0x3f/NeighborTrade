package com.neighbortrade.module.product;

import com.neighbortrade.module.product.service.LocalProductImageStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class LocalProductImageStorageTest {

    private static final byte[] PNG = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02
    };

    @TempDir
    Path root;

    @Test
    void normalFileInsideRootIsRead() throws IOException {
        Files.write(root.resolve("normal.png"), PNG);
        LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());

        Optional<LocalProductImageStorage.StoredImageContent> content =
                storage.load("LOCAL", null, "normal.png");

        assertThat(content).isPresent();
        assertThat(content.orElseThrow().bytes()).containsExactly(PNG);
    }

    @Test
    void parentTraversalIsRejected() throws IOException {
        Path outside = root.getParent().resolve("stage0-storage-outside.png");
        Files.write(outside, PNG);
        try {
            LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());
            assertThat(storage.load("LOCAL", null, "../" + outside.getFileName())).isEmpty();
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void absolutePathIsRejected() throws IOException {
        Path outside = root.getParent().resolve("stage0-storage-absolute.png");
        Files.write(outside, PNG);
        try {
            LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());
            assertThat(storage.load("LOCAL", null, outside.toAbsolutePath().toString())).isEmpty();
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void storeReadAndDeleteRoundTrip() throws IOException {
        LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());

        storage.store("stored/photo.png", PNG);

        assertThat(storage.load("LOCAL", null, "stored/photo.png")).isPresent();
        storage.delete("stored/photo.png");
        assertThat(storage.load("LOCAL", null, "stored/photo.png")).isEmpty();
    }

    @Test
    void storeDoesNotOverwriteAnExistingObjectKey() throws IOException {
        LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());
        storage.store("same.png", PNG);
        byte[] replacement = {1, 2, 3};

        assertThatThrownBy(() -> storage.store("same.png", replacement))
                .isInstanceOf(IOException.class);
        assertThat(storage.load("LOCAL", null, "same.png").orElseThrow().bytes())
                .containsExactly(PNG);
    }

    @Test
    void concurrentWritesToTheSameObjectKeyHaveOneWinnerAndCompleteContent() throws Exception {
        LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());
        byte[] first = {1, 2, 3, 4, 5};
        byte[] second = {9, 8, 7, 6, 5};
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (byte[] payload : List.of(first, second)) {
                results.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        storage.store("race.png", payload);
                        return true;
                    } catch (IOException ex) {
                        return false;
                    }
                }));
            }
            start.countDown();
            int winners = 0;
            for (Future<Boolean> result : results) {
                if (result.get(15, TimeUnit.SECONDS)) {
                    winners++;
                }
            }
            assertThat(winners).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        byte[] stored = storage.load("LOCAL", null, "race.png").orElseThrow().bytes();
        assertThat(java.util.Arrays.equals(stored, first) || java.util.Arrays.equals(stored, second)).isTrue();
    }

    @Test
    void failedHardLinkPublishLeavesNoTargetOrTemporaryFile() throws IOException {
        LocalProductImageStorage storage = new LocalProductImageStorage(root.toString(),
                (link, existing) -> {
                    throw new UnsupportedOperationException("hard links unavailable");
                });

        assertThatThrownBy(() -> storage.store("failed.png", PNG))
                .isInstanceOf(IOException.class);
        assertThat(root.resolve("failed.png")).doesNotExist();
        try (var files = Files.list(root)) {
            assertThat(files.filter(path -> path.getFileName().toString().startsWith("failed.png.tmp-")))
                    .isEmpty();
        }
    }

    @Test
    void ordinaryFileSystemErrorIsNotTreatedAsASuccessfulFallback() throws IOException {
        LocalProductImageStorage storage = new LocalProductImageStorage(root.toString(),
                (link, existing) -> {
                    throw new FileSystemException("permission denied");
                });

        assertThatThrownBy(() -> storage.store("denied.png", PNG))
                .isInstanceOf(IOException.class);
        assertThat(root.resolve("denied.png")).doesNotExist();
        try (var files = Files.list(root)) {
            assertThat(files.filter(path -> path.getFileName().toString().startsWith("denied.png.tmp-")))
                    .isEmpty();
        }
    }

    @Test
    void rootWithASymbolicLinkAncestorIsRejected() throws IOException {
        Path realAncestor = root.resolve("real-ancestor");
        Files.createDirectory(realAncestor);
        Path nested = realAncestor.resolve("nested");
        Files.createDirectory(nested);
        Path linkAncestor = root.resolve("linked-ancestor");
        try {
            createSymbolicLinkOrSkip(linkAncestor, realAncestor);
            LocalProductImageStorage storage =
                    new LocalProductImageStorage(linkAncestor.resolve("nested").toString());
            assertThat(storage.load("LOCAL", null, "inside.png")).isEmpty();
            assertThatThrownBy(() -> storage.store("inside.png", PNG))
                    .isInstanceOf(IOException.class);
        } finally {
            Files.deleteIfExists(linkAncestor);
            Files.deleteIfExists(nested);
            Files.deleteIfExists(realAncestor);
        }
    }

    @Test
    void storeAndDeleteRejectParentTraversalAndAbsoluteKeys() {
        LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());

        assertThatThrownBy(() -> storage.store("../escape.png", PNG))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> storage.store(root.resolve("absolute.png").toAbsolutePath().toString(), PNG))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> storage.delete("../escape.png"))
                .isInstanceOf(IOException.class);
    }

    @Test
    void symbolicLinkFileReadWriteAndDeleteAreRejected() throws IOException {
        Path target = root.resolve("link-target.png");
        Files.write(target, PNG);
        Path link = root.resolve("link-file.png");
        try {
            createSymbolicLinkOrSkip(link, target);
            LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());
            assertThat(storage.load("LOCAL", null, "link-file.png")).isEmpty();
            assertThatThrownBy(() -> storage.store("link-file.png", PNG))
                    .isInstanceOf(IOException.class);
            assertThatThrownBy(() -> storage.delete("link-file.png"))
                    .isInstanceOf(IOException.class);
        } finally {
            Files.deleteIfExists(link);
            Files.deleteIfExists(target);
        }
    }

    @Test
    void symbolicLinkDirectoryReadAndWriteAreRejected() throws IOException {
        Path realDirectory = root.resolve("real-directory");
        Files.createDirectory(realDirectory);
        Files.write(realDirectory.resolve("inside.png"), PNG);
        Path linkDirectory = root.resolve("link-directory");
        try {
            createSymbolicLinkOrSkip(linkDirectory, realDirectory);
            LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());
            assertThat(storage.load("LOCAL", null, "link-directory/inside.png")).isEmpty();
            assertThatThrownBy(() -> storage.store("link-directory/new.png", PNG))
                    .isInstanceOf(IOException.class);
            assertThatThrownBy(() -> storage.delete("link-directory/inside.png"))
                    .isInstanceOf(IOException.class);
        } finally {
            Files.deleteIfExists(linkDirectory);
            Files.deleteIfExists(realDirectory.resolve("inside.png"));
            Files.deleteIfExists(realDirectory);
        }
    }

    private static void createSymbolicLinkOrSkip(Path link, Path target) throws IOException {
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | FileSystemException | SecurityException ex) {
            assumeTrue(false, "Symbolic links are not supported in this test environment");
        }
    }

    @Test
    void directoryTargetIsRejected() throws IOException {
        Files.createDirectory(root.resolve("directory.png"));
        LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());

        assertThat(storage.load("LOCAL", null, "directory.png")).isEmpty();
    }

    @Test
    void missingTargetIsRejected() {
        LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());

        assertThat(storage.load("LOCAL", null, "missing.png")).isEmpty();
    }

    @Test
    void symbolicLinkOutsideRootIsRejected() throws IOException {
        Path outside = root.getParent().resolve("stage0-storage-link-target.png");
        Files.write(outside, PNG);
        Path link = root.resolve("link.png");
        try {
            try {
                Files.createSymbolicLink(link, outside);
            } catch (UnsupportedOperationException | FileSystemException | SecurityException ex) {
                assumeTrue(false, "Symbolic links are not supported in this test environment");
            }

            LocalProductImageStorage storage = new LocalProductImageStorage(root.toString());
            assertThat(storage.load("LOCAL", null, "link.png")).isEmpty();
        } finally {
            Files.deleteIfExists(link);
            Files.deleteIfExists(outside);
        }
    }
}