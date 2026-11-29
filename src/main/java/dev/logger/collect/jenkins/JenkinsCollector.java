package dev.logger.collect.jenkins;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import dev.logger.collect.Collector;
import dev.logger.config.LoggerProperties;

/**
 * Jenkins 수집기 (pull 모드: Jenkins API polling).
 * push 모드에서는 꺼지고, 대신 수집 API 가 같은 응답을 받는다 (3단계).
 * <p>
 * TODO(1단계): 빌드 목록 → wfapi/describe (stage) → consoleText 를 가져와 공통 모델로 바꿔 저장.
 */
@Component
public class JenkinsCollector implements Collector {

    private static final Logger log = LoggerFactory.getLogger(JenkinsCollector.class);

    private final LoggerProperties.Jenkins config;

    public JenkinsCollector(LoggerProperties properties) {
        this.config = properties.jenkins();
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
        log.debug("jenkins: 아직 구현 전 (대상 잡 {}개)", config.jobs().size());
    }
}
