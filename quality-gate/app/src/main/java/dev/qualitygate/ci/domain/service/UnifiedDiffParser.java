package dev.qualitygate.ci.domain.service;

import dev.qualitygate.shared.kernel.ChangedFile;
import dev.qualitygate.shared.kernel.PrDiff;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Parses the output of {@code git diff -M --unified=0 <base> HEAD} into a {@link PrDiff}.
 *
 * <p>The input is untrusted (PR-controlled file names and content). The parser is a single linear scan with no
 * regular expressions, never runs git and never throws: a section whose path cannot be determined is dropped,
 * and malformed hunk text is passed through unchanged (it simply touches nothing).
 *
 * <p>Patch conventions, relied on by {@link PrDiff#touches}:
 * <ul>
 *   <li>text change: the hunks only (no headers);</li>
 *   <li>pure rename, mode change, deleted file: empty string, so nothing counts as touched and findings in a
 *       pure-renamed file stay existing (a deleted file is kept, under its old path);</li>
 *   <li>binary file: {@code null}, so the whole file counts as changed.</li>
 * </ul>
 * Only the {@code diff --git a/x b/x} header is ever trusted for the path as a last resort (binary files and
 * mode-only changes have no {@code ---}/{@code +++} lines); otherwise {@code +++}, {@code ---} and
 * {@code rename to/from} win.
 */
public final class UnifiedDiffParser {

    private static final String DIFF_HEADER = "diff --git ";
    private static final String DEV_NULL = "/dev/null";

    private UnifiedDiffParser() {
    }

    public static PrDiff parse(String unifiedDiff) {
        List<ChangedFile> files = new ArrayList<>();
        if (unifiedDiff == null || unifiedDiff.isEmpty()) {
            return new PrDiff(files);
        }
        Section current = null;
        int length = unifiedDiff.length();
        int pos = 0;
        while (pos < length) {
            int nl = unifiedDiff.indexOf('\n', pos);
            int end = nl < 0 ? length : nl;
            String line = unifiedDiff.substring(pos, end);
            pos = end + 1;
            if (line.startsWith(DIFF_HEADER)) {
                finish(current, files);
                current = new Section(stripCr(line).substring(DIFF_HEADER.length()));
            } else if (current != null) {
                current.accept(line);
            }
        }
        finish(current, files);
        return new PrDiff(files);
    }

    private static void finish(Section s, List<ChangedFile> out) {
        if (s == null) {
            return;
        }
        String path = s.path();
        if (path == null || path.isEmpty()) {
            return;
        }
        String previous = s.renameFrom != null && !s.renameFrom.equals(path) ? s.renameFrom : null;
        out.add(new ChangedFile(path, previous, s.binary ? null : s.deleted ? "" : s.patch.toString()));
    }

    private static String stripCr(String s) {
        return s.endsWith("\r") ? s.substring(0, s.length() - 1) : s;
    }

    private static final class Section {
        private final String header;
        private String oldPath;
        private String newPath;
        private String renameFrom;
        private String renameTo;
        private boolean binary;
        private boolean deleted;
        private boolean inHunk;
        private boolean hasHunkLine;
        private final StringBuilder patch = new StringBuilder();

        Section(String header) {
            this.header = header;
        }

        void accept(String raw) {
            if (inHunk) {
                // Hunk content always starts with a marker character, so header look-alikes inside it are content.
                if (raw.startsWith("@@") || raw.startsWith("+") || raw.startsWith("-") || raw.startsWith(" ")
                        || raw.startsWith("\\")) {
                    append(raw);
                }
                return;
            }
            String line = stripCr(raw);
            if (line.startsWith("@@")) {
                inHunk = true;
                append(raw);
            } else if (line.startsWith("--- ")) {
                oldPath = filePath(line.substring(4), true);
            } else if (line.startsWith("+++ ")) {
                newPath = filePath(line.substring(4), true);
            } else if (line.startsWith("rename from ")) {
                renameFrom = filePath(line.substring("rename from ".length()), false);
            } else if (line.startsWith("rename to ")) {
                renameTo = filePath(line.substring("rename to ".length()), false);
            } else if (line.startsWith("deleted file mode") || line.equals("+++ /dev/null")) {
                deleted = true;
            } else if (line.startsWith("Binary files ") || line.equals("GIT binary patch")) {
                binary = true;
            }
        }

        private void append(String line) {
            if (hasHunkLine) {
                patch.append('\n');
            }
            hasHunkLine = true;
            patch.append(line);
        }

        String path() {
            if (renameTo != null) {
                return renameTo;
            }
            if (newPath != null) {
                return newPath;
            }
            if (oldPath != null) {
                return oldPath; // deleted file: "+++ /dev/null" maps to null above
            }
            return pathFromHeader(header);
        }
    }

    /**
     * A path from a {@code ---}/{@code +++}/{@code rename} line. Returns null for {@code /dev/null} and for
     * unparsable quoting. Git appends a TAB to unquoted names containing spaces (and, with quoting, after the
     * closing quote), so everything from the first TAB on is dropped.
     */
    private static String filePath(String s, boolean stripPrefix) {
        String p;
        if (s.startsWith("\"")) {
            int close = closingQuote(s, 0);
            p = close < 0 ? null : unquote(s.substring(1, close));
        } else {
            int tab = s.indexOf('\t');
            p = tab < 0 ? s : s.substring(0, tab);
        }
        if (p == null || p.equals(DEV_NULL)) {
            return null;
        }
        if (stripPrefix && (p.startsWith("a/") || p.startsWith("b/"))) {
            p = p.substring(2);
        }
        return p;
    }

    /** Last-resort path from {@code a/<path> b/<path>}; null when ambiguous. */
    private static String pathFromHeader(String rest) {
        if (rest.startsWith("\"")) {
            int close = closingQuote(rest, 0);
            if (close < 0 || close + 2 >= rest.length() || rest.charAt(close + 1) != ' ') {
                return null;
            }
            return filePath(rest.substring(close + 2), true);
        }
        int quotedSecond = rest.indexOf(" \"");
        if (quotedSecond > 0) {
            return filePath(rest.substring(quotedSecond + 1), true);
        }
        int n = rest.length();
        if (n % 2 == 1 && rest.charAt(n / 2) == ' ') {
            String left = rest.substring(0, n / 2);
            String right = rest.substring(n / 2 + 1);
            if (left.startsWith("a/") && right.startsWith("b/") && left.substring(2).equals(right.substring(2))) {
                return right.substring(2);
            }
        }
        int space = rest.indexOf(' ');
        if (space > 0 && space == rest.lastIndexOf(' ') && rest.startsWith("a/", 0)
                && rest.startsWith("b/", space + 1)) {
            return rest.substring(space + 3);
        }
        return null;
    }

    private static int closingQuote(String s, int open) {
        for (int i = open + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '"') {
                return i;
            }
        }
        return -1;
    }

    /** Decodes git's C-style quoting (octal bytes, UTF-8). Returns null when malformed. */
    private static String unquote(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c != '\\') {
                int cp = s.codePointAt(i);
                out.writeBytes(new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8));
                i += Character.charCount(cp);
                continue;
            }
            if (i + 1 >= s.length()) {
                return null;
            }
            char e = s.charAt(i + 1);
            int simple = switch (e) {
                case 'a' -> 7;
                case 'b' -> 8;
                case 't' -> 9;
                case 'n' -> 10;
                case 'v' -> 11;
                case 'f' -> 12;
                case 'r' -> 13;
                case '"', '\\' -> e;
                default -> -1;
            };
            if (simple >= 0) {
                out.write(simple);
                i += 2;
            } else if (e >= '0' && e <= '7') {
                int value = 0;
                int digits = 0;
                int j = i + 1;
                while (j < s.length() && digits < 3 && s.charAt(j) >= '0' && s.charAt(j) <= '7') {
                    value = value * 8 + (s.charAt(j) - '0');
                    j++;
                    digits++;
                }
                if (value > 255) {
                    return null;
                }
                out.write(value);
                i = j;
            } else {
                return null;
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
