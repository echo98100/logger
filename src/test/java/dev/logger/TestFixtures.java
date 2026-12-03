package dev.logger;

import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.util.unit.DataSize;

import dev.logger.config.LoggerProperties;

public final class TestFixtures {

    private TestFixtures() {
    }

    /** application.yml 처럼 "logger." 아래 키로 설정을 만든다. 나머지는 기본값. */
    public static LoggerProperties properties(Map<String, String> values) {
        Map<String, String> prefixed = new HashMap<>();
        values.forEach((k, v) -> prefixed.put("logger." + k, v));
        return new Binder(new MapConfigurationPropertySource(prefixed))
                .bindOrCreate("logger", LoggerProperties.class);
    }

    public static LoggerProperties properties(int maxRuns, DataSize perStage) {
        return properties(Map.of(
                "store.max-runs", String.valueOf(maxRuns),
                "store.max-log-bytes-per-stage", perStage.toBytes() + "B"));
    }
}
