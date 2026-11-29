package dev.logger;

import java.time.Duration;
import java.util.List;

import org.springframework.util.unit.DataSize;

import dev.logger.config.LoggerProperties;

public final class TestFixtures {

    private TestFixtures() {
    }

    public static LoggerProperties properties(int maxRuns, DataSize perStage) {
        return new LoggerProperties(
                new LoggerProperties.GitHub(null, "https://api.github.com", Duration.ofMinutes(2), List.of()),
                new LoggerProperties.Jenkins(LoggerProperties.JenkinsMode.PULL, null, null, null,
                        Duration.ofMinutes(2), List.of(), null),
                new LoggerProperties.Correlation(null, null),
                new LoggerProperties.Analysis(40, null, null),
                new LoggerProperties.Store(maxRuns, perStage, DataSize.ofMegabytes(64), Duration.ofDays(7)),
                new LoggerProperties.Masking(List.of()),
                new LoggerProperties.Llm(false));
    }
}
