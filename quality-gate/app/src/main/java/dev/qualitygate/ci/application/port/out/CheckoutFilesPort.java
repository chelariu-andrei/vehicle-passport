package dev.qualitygate.ci.application.port.out;

import java.nio.file.Path;
import java.util.List;

/** Read-only access to files of the local checkouts and to the diff file. */
public interface CheckoutFilesPort {

    /** Lines of a repo-relative file inside {@code checkout}; null when absent, too large or outside it. */
    List<String> lines(Path checkout, String file);

    /** The unified diff text; throws {@link java.io.UncheckedIOException} with a readable message on failure. */
    String readDiff(Path file);
}
