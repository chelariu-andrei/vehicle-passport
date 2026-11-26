package dev.qualitygate.ci.infrastructure.workspace;

import dev.qualitygate.ci.application.port.out.CheckoutFilesPort;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;

/** Reads checkout files confined to the checkout (symlinks resolved) and size-capped; PR content is untrusted. */
@ApplicationScoped
public class LocalCheckoutFiles implements CheckoutFilesPort {

    static final long MAX_SOURCE_BYTES = 5L * 1024 * 1024;
    static final long MAX_DIFF_BYTES = 64L * 1024 * 1024;

    @Override
    public List<String> lines(Path checkout, String file) {
        if (file == null) {
            return null;
        }
        try {
            Path root = checkout.toAbsolutePath().normalize();
            Path p = root.resolve(file).normalize();
            if (!p.startsWith(root) || !Files.isRegularFile(p)) {
                return null;
            }
            if (!p.toRealPath().startsWith(root.toRealPath()) || Files.size(p) > MAX_SOURCE_BYTES) {
                return null;
            }
            return new String(Files.readAllBytes(p), StandardCharsets.UTF_8).lines().toList();
        } catch (IOException | InvalidPathException e) {
            return null;
        }
    }

    @Override
    public String readDiff(Path file) {
        try {
            if (Files.size(file) > MAX_DIFF_BYTES) {
                throw new IOException("larger than " + MAX_DIFF_BYTES / (1024 * 1024) + " MiB");
            }
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read diff file " + file + ": " + e.getMessage(), e);
        }
    }
}
