package dev.qualitygate.shared.kernel;

/** Text helpers for attacker-controlled strings that end up in files and console output. */
public final class SafeText {

    private SafeText() {
    }

    /** Replaces every unpaired surrogate with U+FFFD, so the text always encodes to valid UTF-8. */
    public static String scrub(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean lone = false;
            if (Character.isHighSurrogate(c)) {
                if (i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1))) {
                    if (sb != null) {
                        sb.append(c).append(text.charAt(i + 1));
                    }
                    i++;
                    continue;
                }
                lone = true;
            } else if (Character.isLowSurrogate(c)) {
                lone = true;
            }
            if (lone && sb == null) {
                sb = new StringBuilder(text.length()).append(text, 0, i);
            }
            if (sb != null) {
                sb.append(lone ? '�' : c);
            }
        }
        return sb == null ? text : sb.toString();
    }

    /** At most {@code max} UTF-16 units, never ending inside a surrogate pair; scrubbed first. */
    public static String cut(String text, int max) {
        String s = scrub(text);
        if (s.length() <= max) {
            return s;
        }
        int end = max;
        if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(0, end);
    }

    /**
     * True for a repo-relative file path: not blank, not absolute (leading slash/backslash, drive letter) and
     * without a {@code ..} segment. Anything else is "no location" and is never annotated or exported.
     */
    public static boolean isRepoRelativePath(String file) {
        if (file == null || file.isBlank()) {
            return false;
        }
        if (file.startsWith("/") || file.startsWith("\\")
                || (file.length() >= 2 && file.charAt(1) == ':' && Character.isLetter(file.charAt(0)))) {
            return false;
        }
        for (String segment : file.split("[/\\\\]", -1)) {
            if (segment.equals("..")) {
                return false;
            }
        }
        return true;
    }
}
