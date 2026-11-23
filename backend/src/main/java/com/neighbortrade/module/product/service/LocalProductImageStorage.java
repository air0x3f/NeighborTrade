package com.neighbortrade.module.product.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Local immutable object store. Object keys are server-generated, never
 * client-supplied paths. Every path component is checked for symbolic links;
 * publishing an object is an atomic no-overwrite operation.
 */
@Component
public class LocalProductImageStorage implements ProductImageStorage {

    private static final long MAX_CONTENT_BYTES = 10L * 1024 * 1024;
    private static final String LOCAL_PROVIDER = "LOCAL";

    private final String configuredRoot;
    private final LinkPublisher linkPublisher;

    @Autowired
    public LocalProductImageStorage(
            @Value("${neighbortrade.storage.image-root:}") String configuredRoot) {
        this(configuredRoot, Files::createLink);
    }

    public LocalProductImageStorage(String configuredRoot, LinkPublisher linkPublisher) {
        this.configuredRoot = configuredRoot;
        this.linkPublisher = linkPublisher;
    }

    @FunctionalInterface
    public interface LinkPublisher {
        void create(Path link, Path existing) throws IOException;
    }

    @Override
    public Optional<StoredImageContent> load(String storageProvider, String bucketName, String objectKey) {
        if (!isAvailable()
                || storageProvider == null
                || !LOCAL_PROVIDER.equals(storageProvider.toUpperCase(Locale.ROOT))
                || objectKey == null
                || objectKey.isBlank()) {
            return Optional.empty();
        }

        try {
            Path root = existingRoot();
            Path target = resolveExistingPath(root, objectKey);
            if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                return Optional.empty();
            }
            Path realRoot = root.toRealPath();
            Path realTarget = target.toRealPath();
            if (!realTarget.startsWith(realRoot) || Files.size(realTarget) > MAX_CONTENT_BYTES) {
                return Optional.empty();
            }
            return Optional.of(new StoredImageContent(Files.readAllBytes(realTarget)));
        } catch (IOException | RuntimeException ex) {
            return Optional.empty();
        }
    }

    @Override
    public void store(String objectKey, byte[] bytes) throws IOException {
        if (!isAvailable()) {
            throw new IOException("Image storage root is not configured");
        }
        if (bytes == null || bytes.length == 0) {
            throw new IOException("Image content is empty");
        }
        if (bytes.length > MAX_CONTENT_BYTES) {
            throw new IOException("Image content is too large");
        }

        Path root = ensureRoot();
        Path target = resolveNewPath(root, objectKey);
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException("Image object already exists");
        }

        Path temp = target.resolveSibling(target.getFileName() + ".tmp-" + UUID.randomUUID());
        try {
            Files.write(temp, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            publishWithoutOverwrite(temp, target);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @Override
    public void delete(String objectKey) throws IOException {
        if (!isAvailable()) {
            return;
        }
        Path root = existingRoot();
        Path target = resolveExistingPath(root, objectKey);
        if (Files.isSymbolicLink(target)) {
            throw new IOException("Refusing to delete a symbolic link");
        }
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Image object is not a regular file");
        }
        Files.deleteIfExists(target);
    }

    private void publishWithoutOverwrite(Path temp, Path target) throws IOException {
        // A hard link is an atomic no-overwrite publish of an already-complete
        // temporary file. There is deliberately no create-empty-target fallback:
        // a target that can be observed while it is still being written is not a
        // valid immutable image object.
        try {
            linkPublisher.create(target, temp);
        } catch (UnsupportedOperationException ex) {
            throw new IOException("Hard-link publishing is not supported by this file system", ex);
        }
    }

    private Path existingRoot() throws IOException {
        Path root = configuredRootPath();
        validateRootComponents(root);
        return root;
    }

    private Path ensureRoot() throws IOException {
        Path root = configuredRootPath();
        Path current = root.getRoot();
        if (current == null || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Image storage root has no usable file-system root");
        }
        for (Path part : root) {
            current = current.resolve(part);
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(current)
                        || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Unsafe image storage root path");
                }
            } else {
                Files.createDirectory(current);
            }
        }
        validateRootComponents(root);
        return root;
    }

    private Path configuredRootPath() {
        return Paths.get(configuredRoot).toAbsolutePath().normalize();
    }

    private static void validateRootComponents(Path root) throws IOException {
        Path current = root.getRoot();
        if (current == null) {
            throw new IOException("Image storage root is not absolute");
        }
        for (Path part : root) {
            current = current.resolve(part);
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)
                    || Files.isSymbolicLink(current)
                    || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Image storage root path contains a symlink, non-directory, or missing component");
            }
        }
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Image storage root is not a regular directory");
        }
    }

    private static Path resolveExistingPath(Path root, String objectKey) throws IOException {
        Path target = resolveKey(root, objectKey);
        checkExistingPathComponents(root, target);
        return target;
    }

    private static Path resolveNewPath(Path root, String objectKey) throws IOException {
        Path target = resolveKey(root, objectKey);
        createOrCheckParentDirectories(root, target.getParent());
        if (Files.isSymbolicLink(target)) {
            throw new IOException("Refusing to write through a symbolic link");
        }
        return target;
    }

    private static Path resolveKey(Path root, String objectKey) throws IOException {
        if (objectKey == null || objectKey.isBlank()) {
            throw new IOException("Object key is empty");
        }
        Path relative;
        try {
            relative = Paths.get(objectKey);
        } catch (RuntimeException ex) {
            throw new IOException("Object key is invalid", ex);
        }
        if (relative.isAbsolute() || objectKey.startsWith("/") || objectKey.startsWith("\\")) {
            throw new IOException("Absolute object keys are not allowed");
        }
        for (Path part : relative) {
            if ("..".equals(part.toString())) {
                throw new IOException("Parent traversal is not allowed");
            }
        }
        Path target = root.resolve(relative).normalize();
        if (!target.startsWith(root)) {
            throw new IOException("Object key escapes the image root");
        }
        return target;
    }

    private static void checkExistingPathComponents(Path root, Path target) throws IOException {
        Path current = root;
        Path relative = root.relativize(target);
        for (int i = 0; i < relative.getNameCount(); i++) {
            current = current.resolve(relative.getName(i));
            if (Files.isSymbolicLink(current)) {
                throw new IOException("Symbolic links are not allowed in object paths");
            }
            if (i < relative.getNameCount() - 1
                    && Files.exists(current, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Object path component is not a directory");
            }
        }
    }

    private static void createOrCheckParentDirectories(Path root, Path parent) throws IOException {
        Path relative = root.relativize(parent);
        Path current = root;
        for (Path part : relative) {
            current = current.resolve(part);
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(current) || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Object path component is not a safe directory");
                }
            } else {
                Files.createDirectory(current);
            }
        }
    }

    public boolean isAvailable() {
        return configuredRoot != null && !configuredRoot.isBlank();
    }
}