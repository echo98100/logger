package dev.logger.ingest;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import dev.logger.config.LoggerProperties;
import dev.logger.model.Run;
import dev.logger.store.RunStore;

/**
 * 배포 실행을 원래 앱 커밋(traceSha)에 잇는다.
 * 1) 배포 커밋 메시지 정규식 → 2) 로그의 이미지 태그 정규식. 짧은 sha 는 저장된 실행의 전체 sha 로 넓힌다.
 */
@Component
public class TraceResolver {

    private final Pattern commitMessage;
    private final Pattern imageTag;
    private final RunStore store;

    public TraceResolver(LoggerProperties properties, RunStore store) {
        LoggerProperties.Correlation c = properties.correlation();
        this.commitMessage = compile(c.deployCommitMessage());
        this.imageTag = compile(c.imageTag());
        this.store = store;
    }

    private static Pattern compile(String regex) {
        return StringUtils.hasText(regex) ? Pattern.compile(regex, Pattern.MULTILINE) : null;
    }

    /**
     * @param commitMessages 배포 실행이 받은 커밋 메시지 (최근 것이 마지막)
     * @param logs           단계 로그 (메시지로 못 찾을 때만 본다)
     */
    public String resolve(List<String> commitMessages, Iterable<String> logs) {
        String sha = null;
        if (commitMessage != null) {
            for (int i = commitMessages.size() - 1; i >= 0 && sha == null; i--) {
                sha = find(commitMessage, commitMessages.get(i));
            }
        }
        if (sha == null && imageTag != null && logs != null) {
            for (String log : logs) {
                sha = find(imageTag, log);
                if (sha != null) {
                    break;
                }
            }
        }
        return sha == null ? null : expand(sha.toLowerCase(Locale.ROOT));
    }

    private static String find(Pattern pattern, String text) {
        if (text == null) {
            return null;
        }
        Matcher m = pattern.matcher(text);
        String last = null;
        while (m.find()) {
            last = m.group("sha");
        }
        return last;
    }

    /** 짧은 sha 를 이미 수집한 실행의 전체 sha 로 바꾼다. 못 찾으면 그대로. */
    private String expand(String sha) {
        if (sha.length() == 40) {
            return sha;
        }
        return store.allRuns().stream()
                .map(Run::traceSha)
                .filter(s -> s != null && s.length() == 40 && s.startsWith(sha))
                .findFirst()
                .orElse(sha);
    }
}
