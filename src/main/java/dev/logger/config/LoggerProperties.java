package dev.logger.config;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;

/**
 * {@code logger.*} 설정. 값의 의미는 README 의 "설정" 을 참고.
 */
@ConfigurationProperties("logger")
public record LoggerProperties(
        @DefaultValue GitHub github,
        @DefaultValue Jenkins jenkins,
        @DefaultValue Correlation correlation,
        @DefaultValue Analysis analysis,
        @DefaultValue Store store,
        @DefaultValue Masking masking,
        @DefaultValue Llm llm) {

    public record GitHub(
            String token,
            @DefaultValue("https://api.github.com") String apiUrl,
            @DefaultValue("2m") Duration pollInterval,
            @DefaultValue List<Repository> repositories) {

        /** 토큰과 대상 저장소가 모두 있어야 수집한다. */
        public boolean enabled() {
            return StringUtils.hasText(token) && !repositories.isEmpty();
        }
    }

    /** @param workflows 워크플로 파일 이름 (예: ci.yml). 비우면 전체. */
    public record Repository(String owner, String name, @DefaultValue List<String> workflows) {

        public String fullName() {
            return owner + "/" + name;
        }
    }

    public enum JenkinsMode { PULL, PUSH }

    public record Jenkins(
            @DefaultValue("pull") JenkinsMode mode,
            String url,
            String username,
            String apiToken,
            @DefaultValue("2m") Duration pollInterval,
            @DefaultValue List<String> jobs,
            String ingestToken) {

        /** pull 모드이고 주소와 잡이 있어야 polling 한다. */
        public boolean pullEnabled() {
            return mode == JenkinsMode.PULL && StringUtils.hasText(url) && !jobs.isEmpty();
        }
    }

    /**
     * 실행을 잇는 정규식. 이름 있는 그룹 {@code sha}, {@code service}, {@code services} 를 쓴다.
     */
    public record Correlation(String deployCommitMessage, String imageTag) {
    }

    public record Analysis(
            @DefaultValue("40") int contextLines,
            String rulesFile,
            String projectContextFile) {
    }

    /**
     * 메모리 저장 한도. 넘치면 오래된 것부터 버린다.
     *
     * @param maxLogBytesPerStage 단계 하나의 로그 최대 크기. 넘으면 뒤쪽(오류가 있는 쪽)을 남긴다.
     * @param maxTotalLogBytes    전체 로그 최대 크기.
     */
    public record Store(
            @DefaultValue("2000") int maxRuns,
            @DefaultValue("2MB") DataSize maxLogBytesPerStage,
            @DefaultValue("64MB") DataSize maxTotalLogBytes,
            @DefaultValue("7d") Duration retention) {
    }

    public record Masking(@DefaultValue List<String> extraPatterns) {
    }

    public record Llm(@DefaultValue("false") boolean enabled) {
    }
}
