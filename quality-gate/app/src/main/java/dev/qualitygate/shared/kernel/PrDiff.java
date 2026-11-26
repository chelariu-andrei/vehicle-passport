package dev.qualitygate.shared.kernel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Files changed by a PR, with unified-diff patches. */
public record PrDiff(List<ChangedFile> files) {

    private static final Pattern HUNK = Pattern.compile("^@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@.*");

    /** Previous path to new path, for renamed files. */
    public Map<String, String> renames() {
        Map<String, String> m = new HashMap<>();
        for (ChangedFile f : files) {
            if (f.previousPath() != null && !f.previousPath().equals(f.path())) {
                m.put(f.previousPath(), f.path());
            }
        }
        return m;
    }

    /**
     * True when lines {@code line..endLine} of {@code file} (new side) include an added line. Context lines do
     * not count. A file with a null patch counts entirely; an unknown file never touches.
     */
    public boolean touches(String file, int line, int endLine) {
        int end = Math.max(line, endLine);
        for (ChangedFile f : files) {
            if (!f.path().equals(file)) {
                continue;
            }
            if (f.patch() == null) {
                return true;
            }
            return patchTouches(f.patch(), line, end);
        }
        return false;
    }

    private static boolean patchTouches(String patch, int from, int to) {
        int newLine = 0;
        boolean inHunk = false;
        for (String l : patch.split("\r?\n", -1)) {
            Matcher h = HUNK.matcher(l);
            if (h.matches()) {
                newLine = Integer.parseInt(h.group(1));
                inHunk = true;
            } else if (!inHunk || l.startsWith("\\")) {
                continue;
            } else if (l.startsWith("+")) {
                if (newLine >= from && newLine <= to) {
                    return true;
                }
                newLine++;
            } else if (l.startsWith("-")) {
                continue;
            } else {
                newLine++;
            }
        }
        return false;
    }
}
