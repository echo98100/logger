package dev.logger.analysis;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 단계 로그에서 실패 구간만 잘라 낸다.
 * 기준 줄: 규칙이 맞은 줄 → 없으면 첫 {@code ##[error]} 줄 → 없으면 마지막 오류처럼 보이는 줄 → 없으면 끝.
 */
public final class LogExcerpts {

    public static final Pattern ERROR_LINE = Pattern.compile(
            "##\\[error]|\\b(ERROR|FAILED|FAILURE|fatal)\\b|\\berror\\b|\\w(Exception|Error)\\b"
                    + "|CrashLoopBackOff|ImagePullBackOff|OOMKilled|exit code [1-9]");

    private static final int AFTER = 5;

    private LogExcerpts() {
    }

    /** 잘라 낸 구간. startLine 은 1부터. */
    public record Excerpt(int startLine, String text) {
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

    /** 규칙이 맞지 않았을 때의 기본 기준 줄. */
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

    public static Excerpt extract(List<String> lines, Integer ruleLine, int contextLines) {
        if (ruleLine != null) {
            return around(lines, ruleLine, Math.min(contextLines, 20), 10);
        }
        return around(lines, defaultAnchor(lines), contextLines, AFTER);
    }
}
