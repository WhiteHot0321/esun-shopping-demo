package com.esun.shop.service;

import com.esun.shop.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProductImageCleanupJobTest {
    private static final Duration TWO_DAYS = Duration.ofDays(2);

    @TempDir Path root;
    private final ProductRepository products = mock(ProductRepository.class);
    private ProductImageCleanupJob job;

    @BeforeEach
    void setUp() {
        job = new ProductImageCleanupJob(new ProductImageStorageService(root.toString()), products);
        when(products.hasAnyProductImage()).thenReturn(true);
    }

    @Test
    void deletesOnlyOldUnusedFilesThisApplicationWrote() throws IOException {
        Path orphan = file(UUID.randomUUID() + ".png", TWO_DAYS);
        Path used = file(UUID.randomUUID() + ".jpg", TWO_DAYS);
        Path justUploaded = file(UUID.randomUUID() + ".webp", Duration.ofHours(1));
        Path notOurs = file("logo.png", TWO_DAYS);
        Path directory = Files.createDirectory(root.resolve(UUID.randomUUID() + ".png"));
        Files.setLastModifiedTime(directory, FileTime.from(Instant.now().minus(TWO_DAYS)));
        when(products.findReferencedImageUrls(any())).thenAnswer(call -> {
            Collection<String> asked = call.getArgument(0);
            String url = "/uploads/products/" + used.getFileName();
            return asked.contains(url) ? Set.of(url) : Set.of();
        });

        job.run();

        assertThat(orphan).doesNotExist();
        assertThat(used).exists();
        assertThat(justUploaded).exists();
        assertThat(notOurs).exists();
        assertThat(directory).exists();
    }

    @Test
    void deletesNothingWhenTheDatabaseListsNoImageAtAll() throws IOException {
        Path image = file(UUID.randomUUID() + ".png", TWO_DAYS);
        when(products.hasAnyProductImage()).thenReturn(false);

        job.run();

        assertThat(image).exists();
    }

    @Test
    void deletesNothingWhenTheDatabaseCannotBeRead() throws IOException {
        Path image = file(UUID.randomUUID() + ".png", TWO_DAYS);
        when(products.findReferencedImageUrls(any())).thenThrow(new IllegalStateException("database down"));

        job.run();

        assertThat(image).exists();
    }

    @Test
    void missingDirectoryIsNotAnError() throws IOException {
        job = new ProductImageCleanupJob(new ProductImageStorageService(root.resolve("none").toString()), products);

        assertThat(job.cleanUp(Instant.now())).isZero();
    }

    private Path file(String name, Duration age) throws IOException {
        Path file = Files.write(root.resolve(name), new byte[] {1});
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(age)));
        return file;
    }
}
