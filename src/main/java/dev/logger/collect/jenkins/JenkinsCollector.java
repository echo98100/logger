package dev.logger.collect.jenkins;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import dev.logger.collect.Collector;
import dev.logger.config.LoggerProperties;
import dev.logger.ingest.RunIngestor;
import dev.logger.ingest.TraceResolver;
import dev.logger.model.PipelineKind;
import dev.logger.model.RunResult;

/**
 * Jenkins 수집기 (pull 모드: Jenkins API polling).
 * logger 가 Jenkins 에 닿지 않는 곳에 있으면 push 모드 ({@link JenkinsIngestController}) 를 쓴다.
 * 성공한 빌드는 콘솔을 내려받지 않는다 (단계 정보와 원본 링크만).
 */
@Component
public class JenkinsCollector implements Collector {

    private static final Logger log = LoggerFactory.getLogger(JenkinsCollector.class);

    private final LoggerProperties.Jenkins config;
    private final JenkinsClient client;
    private final RunIngestor ingestor;
    private final TraceResolver traces;
    /** "잡#번호" → 마지막으로 본 상태 (끝난 빌드는 다시 처리하지 않음) */
    private final Map<String, String> seen = new ConcurrentHashMap<>();

    public JenkinsCollector(LoggerProperties properties, JenkinsClient client, RunIngestor ingestor,
            TraceResolver traces) {
        this.config = properties.jenkins();
        this.client = client;
        this.ingestor = ingestor;
        this.traces = traces;
    }

    @Override
    public String name() {
        return "jenkins";
    }

    @Override
    public boolean enabled() {
        return config.pullEnabled();
    }

    @Override
    public Duration pollInterval() {
        return config.pollInterval();
    }

    @Override
    public void collect() {
        for (String job : config.jobs()) {
            try {
                collect(job);
            } catch (RestClientException e) {
                log.warn("jenkins: {} 수집 실패 ({})", job, e.getMessage());
            }
        }
    }

    void collect(String job) {
        int processed = 0;
        for (JsonNode b : client.builds(job, config.maxBuildsPerPoll()).path("builds")) {
            long number = b.path("number").asLong();
            String state = b.path("building").asBoolean() ? "building" : b.path("result").asText();
            String key = job + "#" + number;
            if (state.equals(seen.get(key))) {
                continue;
            }
            process(job, number);
            seen.put(key, state);
            processed++;
        }
        if (processed > 0) {
            log.info("jenkins: {} 빌드 {}개 갱신", job, processed);
        }
    }

    private void process(String job, long number) {
        JsonNode build = client.build(job, number);
        JsonNode stages = client.stages(job, number);
        RunResult result = JenkinsMapper.result(build.path("result").asText(null), build.path("building").asBoolean());
        String console = result == RunResult.SUCCESS || result == RunResult.RUNNING ? null : client.console(job, number);
        PipelineKind kind = config.kinds().getOrDefault(job, PipelineKind.OTHER);
        JenkinsMapper.Mapped mapped = JenkinsMapper.map(job, kind, build, stages, console, null, traces);
        ingestor.ingest(mapped.run(), mapped.logs());
    }
}
