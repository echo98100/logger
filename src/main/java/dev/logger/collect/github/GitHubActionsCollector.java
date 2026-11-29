package dev.logger.collect.github;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import dev.logger.collect.Collector;
import dev.logger.config.LoggerProperties;

/**
 * GitHub Actions 수집기 (REST API polling).
 * <p>
 * TODO(1단계): 실행 목록 → job·step → job 로그를 가져와 공통 모델로 바꿔 저장.
 */
@Component
public class GitHubActionsCollector implements Collector {

    private static final Logger log = LoggerFactory.getLogger(GitHubActionsCollector.class);

    private final LoggerProperties.GitHub config;

    public GitHubActionsCollector(LoggerProperties properties) {
        this.config = properties.github();
    }

    @Override
    public String name() {
        return "github-actions";
    }

    @Override
    public boolean enabled() {
        return config.enabled();
    }

    @Override
    public Duration pollInterval() {
        return config.pollInterval();
    }

    @Override
    public void collect() {
        log.debug("github-actions: 아직 구현 전 (대상 저장소 {}개)", config.repositories().size());
    }
}
