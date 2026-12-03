package dev.logger.analysis.llm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import dev.logger.config.LoggerProperties;
import dev.logger.model.Failure;
import dev.logger.model.Failure.Classification;
import dev.logger.model.Run;
import dev.logger.model.Stage;
import dev.logger.store.RunStore;

/**
 * 사용자가 요청한 실패만 LLM 으로 분석한다. 비용을 줄이려고:
 * <ul>
 *   <li>규칙으로 이미 분류된 실패·이미 분석한 실패는 다시 부르지 않는다</li>
 *   <li>오류 줄이 같은 실패(같은 원인의 반복)는 이전 결과를 재사용한다</li>
 *   <li>하루 호출 수 상한</li>
 * </ul>
 */
@Service
public class LlmService {

    private static final Logger log = LoggerFactory.getLogger(LlmService.class);

    public enum Outcome { ANALYZED, REUSED, ALREADY }

    public record Result(Outcome outcome, Classification classification) {
    }

    /** @param remainingToday 오늘 남은 호출 수 */
    public record Status(boolean enabled, String provider, String model, int remainingToday) {
    }

    public static class LimitExceeded extends RuntimeException {
        public LimitExceeded(String message) {
            super(message);
        }
    }

    private final LoggerProperties.Llm config;
    private final LlmAnalyzer analyzer;
    private final RunStore store;
    private final Clock clock;
    private final String projectContext;
    private final Cache<String, Classification> bySignature = Caffeine.newBuilder()
            .maximumSize(1000).expireAfterWrite(Duration.ofDays(7)).build();
    private final AtomicInteger usedToday = new AtomicInteger();
    private volatile LocalDate day;

    @Autowired
    public LlmService(LoggerProperties properties, RunStore store, Clock clock, ObjectMapper json,
            @Qualifier("llmRestClientBuilder") RestClient.Builder builder) {
        this(properties, store, clock, create(properties.llm(), builder, json));
    }

    LlmService(LoggerProperties properties, RunStore store, Clock clock, LlmAnalyzer analyzer) {
        this.config = properties.llm();
        this.store = store;
        this.clock = clock;
        this.analyzer = analyzer;
        this.projectContext = readContext(properties.analysis().projectContextFile());
        this.day = LocalDate.now(clock.withZone(ZoneId.systemDefault()));
        if (analyzer != null) {
            log.info("LLM 분석 켜짐: {} {} (하루 최대 {}회)", analyzer.provider(), config.model(), config.maxCallsPerDay());
        }
    }

    private static LlmAnalyzer create(LoggerProperties.Llm config, RestClient.Builder builder, ObjectMapper json) {
        if (!config.ready()) {
            return null;
        }
        return switch (config.provider().toLowerCase()) {
            case "openai" -> new OpenAiAnalyzer(config, builder, json);
            default -> throw new IllegalStateException("지원하지 않는 logger.llm.provider: " + config.provider());
        };
    }

    public Status status() {
        rollDay();
        return new Status(analyzer != null, config.provider(), config.model(),
                Math.max(0, config.maxCallsPerDay() - usedToday.get()));
    }

    public boolean enabled() {
        return analyzer != null;
    }

    /**
     * @throws IllegalArgumentException 실행·실패가 없음
     * @throws IllegalStateException    LLM 이 꺼져 있음
     * @throws LimitExceeded            하루 상한
     * @throws LlmException             제공자 호출 실패
     */
    public synchronized Result analyze(String runId, int index) {
        Run run = store.findRun(runId).orElseThrow(() -> new IllegalArgumentException("실행이 없습니다"));
        List<Failure> failures = store.findFailures(runId);
        if (index < 0 || index >= failures.size()) {
            throw new IllegalArgumentException("실패 분석이 없습니다");
        }
        Failure failure = failures.get(index);
        if (failure.classification() != null) {
            return new Result(Outcome.ALREADY, failure.classification());
        }
        if (analyzer == null) {
            throw new IllegalStateException("LLM 분석이 꺼져 있습니다");
        }
        String excerpt = failure.excerpt() == null ? "" : failure.excerpt().text();
        String signature = signature(excerpt);
        Classification reused = bySignature.getIfPresent(signature);
        if (reused != null) {
            save(runId, failures, index, reused);
            return new Result(Outcome.REUSED, reused);
        }
        rollDay();
        if (usedToday.get() >= config.maxCallsPerDay()) {
            throw new LimitExceeded("오늘 LLM 분석 횟수(" + config.maxCallsPerDay() + "회)를 다 썼습니다");
        }
        usedToday.incrementAndGet();

        Stage stage = run.stages().stream().filter(s -> s.id().equals(failure.stageId())).findFirst().orElse(null);
        Classification result = analyzer.analyze(new LlmPrompt.Input(
                run.source().id(), run.pipeline(), stage == null ? failure.stageId() : stage.name(),
                failure.stepName(), run.branch(), run.event(), withoutTimestamps(excerpt), projectContext));
        bySignature.put(signature, result);
        save(runId, failures, index, result);
        return new Result(Outcome.ANALYZED, result);
    }

    private void save(String runId, List<Failure> failures, int index, Classification classification) {
        List<Failure> updated = new ArrayList<>(failures);
        Failure f = failures.get(index);
        updated.set(index, new Failure(f.runId(), f.stageId(), f.stepName(), f.excerpt(), classification));
        store.saveFailures(runId, updated);
    }

    private void rollDay() {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.systemDefault()));
        if (!today.equals(day)) {
            day = today;
            usedToday.set(0);
        }
    }

    /** 줄 앞 타임스탬프는 분석에 필요 없고 토큰만 차지하므로 뺀다. */
    static String withoutTimestamps(String excerpt) {
        return excerpt.lines()
                .map(line -> line.replaceFirst("^\\d{4}-\\d{2}-\\d{2}T[\\d:.]+Z\\s", "")
                        .replaceFirst("^\\d{2}:\\d{2}:\\d{2}\\s", ""))
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    /**
     * 오류 줄을 정규화해 만든 서명. 시각·sha·숫자를 지워서 같은 원인의 반복 실패가 같은 값이 된다.
     */
    static String signature(String excerpt) {
        StringBuilder sb = new StringBuilder();
        for (String line : excerpt.split("\n")) {
            String normalized = line
                    .replaceFirst("^\\d{4}-\\d{2}-\\d{2}T[\\d:.]+Z\\s", "")
                    .replaceFirst("^\\d{2}:\\d{2}:\\d{2}\\s", "")
                    .replaceAll("\\b[0-9a-f]{7,40}\\b", "#")
                    .replaceAll("\\d+", "0")
                    .strip();
            if (!normalized.isEmpty()) {
                sb.append(normalized).append('\n');
            }
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String readContext(String file) {
        if (!StringUtils.hasText(file)) {
            return null;
        }
        try {
            String text = Files.readString(Path.of(file));
            return text.length() > 6000 ? text.substring(0, 6000) : text;
        } catch (IOException e) {
            log.warn("프로젝트 설명 파일을 읽지 못했습니다 (건너뜀): {}", file);
            return null;
        }
    }
}
