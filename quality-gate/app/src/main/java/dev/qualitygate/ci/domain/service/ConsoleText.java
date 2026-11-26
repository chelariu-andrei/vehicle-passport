package dev.qualitygate.ci.domain.service;

/**
 * Makes untrusted text safe for one line of CI console output. GitHub Actions treats a line starting with
 * {@code ::} as a workflow command and decodes {@code %0A}-style escapes in command values, so the result has no
 * CR/LF or other control characters, every {@code %} is escaped as {@code %25} and no {@code ::} remains.
 */
public final class ConsoleText {

    public static final int MAX_LENGTH = 2000;

    private ConsoleText() {
    }

    public static String sanitize(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(Math.min(text.length(), MAX_LENGTH) + 16);
        for (int i = 0; i < text.length() && sb.length() < MAX_LENGTH; i++) {
            char c = text.charAt(i);
            if (c == '%') {
                sb.append("%25");
            } else if (Character.isISOControl(c) || c == ' ' || c == ' ') {
                sb.append(' ');
            } else if (c == ':' && sb.length() > 0 && sb.charAt(sb.length() - 1) == ':') {
                sb.append(' ').append(':'); // "::" becomes ": :"
            } else {
                sb.append(c);
            }
        }
        if (sb.length() >= MAX_LENGTH && text.length() > MAX_LENGTH) {
            sb.append(" [truncated]");
        }
        return sb.toString();
    }
}
