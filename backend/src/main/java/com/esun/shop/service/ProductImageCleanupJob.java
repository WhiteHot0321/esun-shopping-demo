package com.esun.shop.service;

import com.esun.shop.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Deletes uploaded image files no product refers to any more: what a crash between "file written" and "row committed"
 * leaves behind, or a file that could not be deleted with its row.
 *
 * <p>Off by default ({@code product.images.orphan-cleanup.enabled}) because it deletes files based on what the
 * database says, and uploaded files are not part of the database backup. Three guards: only names this application
 * generates, only files older than a day (an upload writes its file before its row), and nothing at all when the
 * table is empty, which is far more likely to be the wrong or a fresh database than a shop without any picture.
 */
@Service
@ConditionalOnProperty(name = "product.images.orphan-cleanup.enabled", havingValue = "true")
public class ProductImageCleanupJob {
    private static final Logger log = LoggerFactory.getLogger(ProductImageCleanupJob.class);
    static final Duration MIN_AGE = Duration.ofDays(1);
    private static final int BATCH = 500;

    private final ProductImageStorageService storage;
    private final ProductRepository products;

    public ProductImageCleanupJob(ProductImageStorageService storage, ProductRepository products) {
        this.storage = storage;
        this.products = products;
    }

    @Scheduled(initialDelayString = "${product.images.orphan-cleanup.initial-delay-ms:600000}",
            fixedDelayString = "${product.images.orphan-cleanup.interval-ms:86400000}")
    public void run() {
        try {
            int deleted = cleanUp(Instant.now().minus(MIN_AGE));
            if (deleted > 0) log.info("Deleted {} product image files that no product uses", deleted);
        } catch (IOException | RuntimeException ex) {
            log.warn("Product image cleanup failed; it runs again at the next interval", ex);
        }
    }

    int cleanUp(Instant cutoff) throws IOException {
        List<ProductImageStorageService.StoredImage> candidates = storage.storedBefore(cutoff);
        if (candidates.isEmpty()) return 0;
        if (!products.hasAnyProductImage()) {
            log.warn("Product image cleanup skipped: the database lists no image at all but {} files exist",
                    candidates.size());
            return 0;
        }
        int deleted = 0;
        for (int from = 0; from < candidates.size(); from += BATCH) {
            List<ProductImageStorageService.StoredImage> batch =
                    candidates.subList(from, Math.min(from + BATCH, candidates.size()));
            Set<String> used = products.findReferencedImageUrls(
                    batch.stream().map(ProductImageStorageService.StoredImage::url).toList());
            for (ProductImageStorageService.StoredImage image : batch) {
                if (used.contains(image.url())) continue;
                storage.deleteQuietly(image);
                deleted++;
            }
        }
        return deleted;
    }
}
