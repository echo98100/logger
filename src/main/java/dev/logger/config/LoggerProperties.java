package dev.logger.config;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;

import dev.logger.model.PipelineKind;

/**
 * {@code logger.*} 설정. 값의 의미는 README 의 "설정" 과 config/application.example.yml 을 참고.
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

    /**
     * @param maxRunsPerPoll 저장소마다 한 번에 확인할 최근 실행 수
     */
    public record GitHub(
            String token,
            @DefaultValue("https://api.github.com") String apiUrl,
            @DefaultValue("2m") Duration pollInterval,
            @DefaultValue("20") int maxRunsPerPoll,
            @DefaultValue List<Repository> repositories) {

        /** 토큰과 대상 저장소가 모두 있어야 수집한다. */
        public boolean enabled() {
            return StringUtils.hasText(token) && !repositories.isEmpty();
        }
    }

    /**
     * @param workflows 워크플로 파일 이름 (예: ci.yml). 비우면 전체
     * @param kinds     워크플로 파일 이름 → 종류 (CHECK·BUILD·DEPLOY). 없으면 PR 이면 CHECK, 아니면 OTHER
     */
    public record Repository(
            String owner,
            String name,
            @DefaultValue List<String> workflows,
            @DefaultValue Map<String, PipelineKind> kinds) {

        public String fullName() {
            return owner + "/" + name;
        }
    }

    public enum JenkinsMode { PULL, PUSH }

    /**
     * @param jobs  잡 이름. 폴더 안의 잡은 "folder/job"
     * @param kinds 잡 이름 → 종류. 없으면 OTHER
     */
    public record Jenkins(
            @DefaultValue("pull") JenkinsMode mode,
            String url,
            String username,
            String apiToken,
            @DefaultValue("2m") Duration pollInterval,
            @DefaultValue("10") int maxBuildsPerPoll,
            @DefaultValue List<String> jobs,
            @DefaultValue Map<String, PipelineKind> kinds,
            String ingestToken) {

        /** pull 모드이고 주소와 잡이 있어야 polling 한다. */
        public boolean pullEnabled() {
            return mode == JenkinsMode.PULL && StringUtils.hasText(url) && !jobs.isEmpty();
        }

        /** push 수신은 토큰이 있어야 받는다. */
        public boolean pushEnabled() {
            return mode == JenkinsMode.PUSH && StringUtils.hasText(ingestToken);
        }
    }

    /**
     * 배포 실행을 앱 커밋에 잇는 정규식. 이름 있는 그룹 {@code sha} 를 쓴다.
     *
     * @param deployCommitMessage 배포 커밋 메시지 (Jenkins changeSets) 에 적용
     * @param imageTag            메시지로 못 찾으면 로그 줄에서 찾는다 (예: {@code app:backend-<sha>})
     */
    public record Correlation(String deployCommitMessage, String imageTag) {
    }

    /**
     * @param contextLines       실패 구간 앞쪽으로 남길 줄 수
     * @param projectContextFile LLM 에 같이 줄 프로젝트 설명 (마크다운)
     * @param maxFailuresPerRun  실행 하나에서 분석할 실패 단계 수
     */
    public record Analysis(
            @DefaultValue("40") int contextLines,
            String projectContextFile,
            @DefaultValue("3") int maxFailuresPerRun) {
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

    /** @param extraPatterns 기본 패턴에 더할 정규식 (맞는 부분을 *** 로 바꾼다) */
    public record Masking(@DefaultValue List<String> extraPatterns) {
    }

    /**
     * LLM 분석. 실패가 들어오면 자동으로 분석한다.
     *
     * @param provider          지금은 openai (Chat Completions 호환 API)
     * @param reasoningEffort reasoning 모델에 보낼 값 (minimal·low·medium…). 비우면 보내지 않는다
     * @param maxCallsPerDay  하루 호출 상한 (서버 재시작 시 초기화)
     * @param autoAnalyzeWithin 끝난 지 이 시간 안의 실패만 자동 분석 (더 오래된 실패는 화면의 버튼으로). 0 이면 자동 분석 안 함
     */
    public record Llm(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("openai") String provider,
            @DefaultValue("gpt-5-nano") String model,
            String apiKey,
            @DefaultValue("https://api.openai.com/v1") String baseUrl,
            @DefaultValue("low") String reasoningEffort,
            @DefaultValue("1500") int maxOutputTokens,
            @DefaultValue("50") int maxCallsPerDay,
            @DefaultValue("60s") Duration timeout,
            @DefaultValue("24h") Duration autoAnalyzeWithin) {

        public boolean ready() {
            return enabled && StringUtils.hasText(apiKey);
        }
    }
}
