package dev.logger.api;

import java.time.Duration;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import dev.logger.analysis.RuleEngine;
import dev.logger.analysis.llm.LlmService;
import dev.logger.collect.CollectorScheduler;
import dev.logger.store.RunStore;

/** 화면 첫 진입 시 "무엇이 켜져 있는지" 보여 주기 위한 정보. */
@RestController
public class StatusController {

    public record CollectorStatus(String name, boolean enabled, Duration pollInterval) {
    }

    /** @param demo 데모 데이터로 띄웠는지 (화면에 표시) */
    public record Status(String version, boolean demo, List<CollectorStatus> collectors, long runCount,
            LlmService.Status llm, int rules) {
    }

    private final CollectorScheduler scheduler;
    private final RunStore store;
    private final String version;
    private final boolean demo;
    private final LlmService llm;
    private final RuleEngine rules;

    public StatusController(CollectorScheduler scheduler, RunStore store, ObjectProvider<BuildProperties> build,
            Environment environment, LlmService llm, RuleEngine rules) {
        this.llm = llm;
        this.rules = rules;
        this.scheduler = scheduler;
        this.store = store;
        this.demo = environment.matchesProfiles("demo");
        BuildProperties properties = build.getIfAvailable();
        this.version = properties == null ? "dev" : properties.getVersion();
    }

    @GetMapping("/api/status")
    public Status status() {
        List<CollectorStatus> collectors = scheduler.collectors().stream()
                .map(c -> new CollectorStatus(c.name(), c.enabled(), c.pollInterval()))
                .toList();
        return new Status(version, demo, collectors, store.countRuns(), llm.status(), rules.size());
    }
}
