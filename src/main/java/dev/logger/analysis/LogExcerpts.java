package dev.logger.analysis;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 단계 로그에서 실패 구간만 잘라 낸다.
 * 기준 줄: 첫 {@code ##[error]} 줄 → 없으면 마지막 오류처럼 보이는 줄 → 없으면 끝.
 */
public final class LogExcerpts {

    public static final Pattern ERROR_LINE = Pattern.compile(
            "##\\[error]|\\b(ERROR|FAILED|FAILURE|fatal)\\b|\\berror\\b|\\w(Exception|Error)\\b"
                    + "|CrashLoopBackOff|ImagePullBackOff|OOMKilled|exit code [1-9]");

    private static final Pattern ISO_TIMESTAMP = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}T[\\d:.]+Z\\s");   // GHA
    private static final Pattern CLOCK_TIMESTAMP = Pattern.compile("^\\d{2}:\\d{2}:\\d{2}\\s");          // Jenkins Timestamper

    private static final int AFTER = 5;

    private LogExcerpts() {
    }

    /** 잘라 낸 구간. startLine 은 1부터. */
    public record Excerpt(int startLine, String text) {
    }

    /** 줄 앞 타임스탬프를 뺀다. */
    public static String withoutTimestamp(String line) {
        String result = ISO_TIMESTAMP.matcher(line).replaceFirst("");
        return CLOCK_TIMESTAMP.matcher(result).replaceFirst("");
    }

    public static boolean hasErrorLine(List<String> lines) {
        return lines.stream().anyMatch(line -> ERROR_LINE.matcher(line).find());
    }

    public static Excerpt around(List<String> lines, int anchorIndex, int before, int after) {
        if (lines.isEmpty()) {
            return new Excerpt(1, "");
        }
        int anchor = Math.max(0, Math.min(anchorIndex, lines.size() - 1));
        int from = Math.max(0, anchor - before);
        int to = Math.min(lines.size(), anchor + after + 1);
        return new Excerpt(from + 1, String.join("\n", lines.subList(from, to)));
    }

    /** 실패 구간의 기준 줄. */
    public static int defaultAnchor(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains("##[error]")) {
                return i;
            }
        }
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (ERROR_LINE.matcher(lines.get(i)).find()) {
                return i;
            }
        }
        return lines.size() - 1;
    }

    public static Excerpt extract(List<String> lines, int contextLines) {
        return around(lines, defaultAnchor(lines), contextLines, AFTER);
    }

    /**
     * 실패 구간을 정규화해 만든 서명. 시각·sha·숫자를 지워서 같은 원인의 반복 실패가 같은 값이 된다.
     */
    public static String signature(String excerpt) {
        StringBuilder sb = new StringBuilder();
        for (String line : excerpt.split("\n")) {
            String normalized = withoutTimestamp(line)
                    .replaceAll("\\b[0-9a-f]{7,40}\\b", "#")
                    .replaceAll("\\d+", "0")
                    .strip();
            if (!normalized.isEmpty()) {
                sb.append(normalized).append('\n');
            }
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
