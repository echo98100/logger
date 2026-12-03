package dev.logger.analysis.llm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import dev.logger.analysis.LogExcerpts;
import dev.logger.config.LoggerProperties;
import dev.logger.model.Failure;
import dev.logger.model.Failure.Analysis;
import dev.logger.model.Failure.Classification;
import dev.logger.model.Run;
import dev.logger.model.Stage;
import dev.logger.store.RunStore;

/**
 * 실패를 LLM 으로 분석한다. 실패가 들어오면 자동으로({@link #autoAnalyze}), 화면에서 다시 요청하면 바로({@link #analyze}).
 * 비용을 줄이려고:
 * <ul>
 *   <li>끝난 지 {@code auto-analyze-within} 안의 실패만 자동으로 분석한다 (재시작 후 다시 수집한 오래된 실패는 제외)</li>
 *   <li>이미 분석한 실패는 다시 부르지 않는다</li>
 *   <li>오류 구간이 같은 실패(같은 원인의 반복)는 이전 결과를 재사용한다</li>
 *   <li>하루 호출 수 상한</li>
 * </ul>
 */
@Service
public class LlmService {

    private static final Logger log = LoggerFactory.getLogger(LlmService.class);

    public enum Outcome { ANALYZED, REUSED, ALREADY }

    public record Result(Outcome outcome, Classification classification) {
    }

    /**
     * @param remainingToday    오늘 남은 호출 수
     * @param autoAnalyzeWithin 자동 분석 대상 기간 (0 이면 자동 분석 안 함)
     */
    public record Status(boolean enabled, String provider, String model, int remainingToday,
            Duration autoAnalyzeWithin) {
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
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "llm-auto");
        thread.setDaemon(true);
        return thread;
    });
    private int usedToday;
    private LocalDate day;

    @Autowired
    public LlmService(LoggerProperties properties, RunStore store, Clock clock, ObjectMapper json,
            @Qualifier("llmRestClientBuilder") RestClient.Builder builder) {
        this(properties, store, clock, create(properties.llm(), builder, json));
    }

    /** @param analyzer null 이면 LLM 분석이 꺼진 상태 (테스트·다른 제공자 연결용) */
    public LlmService(LoggerProperties properties, RunStore store, Clock clock, LlmAnalyzer analyzer) {
        this.config = properties.llm();
        this.store = store;
        this.clock = clock;
        this.analyzer = analyzer;
        this.projectContext = readContext(properties.analysis().projectContextFile());
        this.day = today();
        if (analyzer != null) {
            log.info("LLM 분석 켜짐: {} {} (끝난 지 {} 안의 실패 자동 분석, 하루 최대 {}회)", analyzer.provider(),
                    config.model(), config.autoAnalyzeWithin(), config.maxCallsPerDay());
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

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }

    public synchronized Status status() {
        rollDay();
        return new Status(analyzer != null, config.provider(), config.model(),
                Math.max(0, config.maxCallsPerDay() - usedToday), config.autoAnalyzeWithin());
    }

    public boolean enabled() {
        return analyzer != null;
    }

    /**
     * 저장된 실패 중 아직 분석하지 않은 것을 자동 분석 대상으로 올린다. 같은 오류를 이미 분석했으면 바로 재사용한다.
     * 실제 호출은 백그라운드에서 하나씩 한다.
     */
    public void autoAnalyze(Run run) {
        if (analyzer == null || !recentEnough(run)) {
            return;
        }
        store.updateFailures(run.id(), list -> list.stream().map(f -> {
            if (f.classification() != null || f.analysis() != Analysis.NONE) {
                return f;
            }
            Classification reused = f.signature() == null ? null : bySignature.getIfPresent(f.signature());
            return reused != null ? f.with(Analysis.DONE, null, reused) : f.with(Analysis.PENDING, null, null);
        }).toList());
        for (Failure f : store.findFailures(run.id())) {
            if (f.analysis() == Analysis.PENDING) {
                worker.execute(() -> runPending(run.id(), f));
            }
        }
    }

    private boolean recentEnough(Run run) {
        Duration within = config.autoAnalyzeWithin();
        if (within == null || within.isZero() || within.isNegative()) {
            return false;
        }
        Instant at = run.finishedAt() != null ? run.finishedAt() : run.startedAt();
        return at == null || at.isAfter(clock.instant().minus(within));
    }

    private void runPending(String runId, Failure target) {
        try {
            Optional<Run> run = store.findRun(runId);
            Failure current = store.findFailures(runId).stream().filter(target::sameAs).findFirst().orElse(null);
            if (run.isEmpty() || current == null || current.analysis() != Analysis.PENDING) {
                return;
            }
            Classification reused = bySignature.getIfPresent(current.signature());
            if (reused != null) {
                update(runId, current, f -> f.with(Analysis.DONE, null, reused));
                return;
            }
            if (!tryAcquire()) {
                update(runId, current, f -> f.with(Analysis.NONE,
                        "오늘 자동 분석 횟수(" + config.maxCallsPerDay() + "회)를 다 써서 분석하지 않았어요.", null));
                return;
            }
            Classification result = call(run.get(), current);
            update(runId, current, f -> f.with(Analysis.DONE, null, result));
        } catch (LlmException e) {
            log.warn("자동 분석 실패 ({}): {}", runId, e.getMessage());
            update(runId, target, f -> f.with(Analysis.FAILED, e.getMessage(), null));
        } catch (RuntimeException e) {
            log.warn("자동 분석 중 오류 ({})", runId, e);
            update(runId, target, f -> f.with(Analysis.FAILED, "분석 중 오류가 났어요: " + e.getMessage(), null));
        }
    }

    /**
     * 화면에서 요청한 분석 (자동 분석 대상이 아니었거나 실패했을 때 다시 시도).
     *
     * @throws IllegalArgumentException 실행·실패가 없음
     * @throws IllegalStateException    LLM 이 꺼져 있음
     * @throws LimitExceeded            하루 상한
     * @throws LlmException             제공자 호출 실패
     */
    public Result analyze(String runId, int index) {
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
        Classification reused = failure.signature() == null ? null : bySignature.getIfPresent(failure.signature());
        if (reused != null) {
            update(runId, failure, f -> f.with(Analysis.DONE, null, reused));
            return new Result(Outcome.REUSED, reused);
        }
        if (!tryAcquire()) {
            throw new LimitExceeded("오늘 LLM 분석 횟수(" + config.maxCallsPerDay() + "회)를 다 썼습니다");
        }
        update(runId, failure, f -> f.with(Analysis.PENDING, null, null));
        try {
            Classification result = call(run, failure);
            update(runId, failure, f -> f.with(Analysis.DONE, null, result));
            return new Result(Outcome.ANALYZED, result);
        } catch (LlmException e) {
            update(runId, failure, f -> f.with(Analysis.FAILED, e.getMessage(), null));
            throw e;
        }
    }

    private Classification call(Run run, Failure failure) {
        String excerpt = failure.excerpt() == null ? "" : failure.excerpt().text();
        Stage stage = run.stages().stream().filter(s -> s.id().equals(failure.stageId())).findFirst().orElse(null);
        Classification result = analyzer.analyze(new LlmPrompt.Input(
                run.source().id(), run.pipeline(), stage == null ? failure.stageId() : stage.name(),
                failure.stepName(), run.branch(), run.event(), withoutTimestamps(excerpt), projectContext));
        if (failure.signature() != null) {
            bySignature.put(failure.signature(), result);
        }
        return result;
    }

    /** 같은 실패(단계·서명)를 찾아 바꾼다. 그사이 다시 수집돼 목록이 바뀌어도 맞는 항목에 붙는다. */
    private void update(String runId, Failure target, UnaryOperator<Failure> change) {
        store.updateFailures(runId, list -> list.stream().map(f -> f.sameAs(target) ? change.apply(f) : f).toList());
    }

    private synchronized boolean tryAcquire() {
        rollDay();
        if (usedToday >= config.maxCallsPerDay()) {
            return false;
        }
        usedToday++;
        return true;
    }

    private void rollDay() {
        LocalDate today = today();
        if (!today.equals(day)) {
            day = today;
            usedToday = 0;
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ZoneId.systemDefault()));
    }

    /** 줄 앞 타임스탬프는 분석에 필요 없고 토큰만 차지하므로 뺀다. */
    static String withoutTimestamps(String excerpt) {
        return excerpt.lines().map(LogExcerpts::withoutTimestamp).collect(Collectors.joining("\n"));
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
