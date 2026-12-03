package dev.logger.analysis.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import dev.logger.TestFixtures;
import dev.logger.analysis.LogExcerpts;
import dev.logger.config.LoggerProperties;
import dev.logger.model.Failure;
import dev.logger.model.Failure.Analysis;
import dev.logger.model.Failure.Category;
import dev.logger.model.Failure.Classification;
import dev.logger.model.LogChunk;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Source;
import dev.logger.store.InMemoryRunStore;

class LlmServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-03T05:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private final AtomicInteger calls = new AtomicInteger();

    /** "fail" 이 들어간 로그는 호출 실패로 */
    private final LlmAnalyzer fake = new LlmAnalyzer() {
        @Override
        public String provider() {
            return "fake";
        }

        @Override
        public Classification analyze(LlmPrompt.Input input) {
            calls.incrementAndGet();
            if (input.log().contains("fail")) {
                throw new LlmException("OpenAI 호출 실패 (500): boom");
            }
            return new Classification(Category.CODE, "t", "boom", "c", List.of(), 0.7, List.of());
        }
    };

    private static LoggerProperties properties(int maxCallsPerDay) {
        return TestFixtures.properties(Map.of("llm.enabled", "true", "llm.api-key", "k",
                "llm.max-calls-per-day", String.valueOf(maxCallsPerDay)));
    }

    private static Run run(InMemoryRunStore store, long n, String log, Duration finishedAgo) {
        String id = Run.idOf(Source.JENKINS, null, "deploy", String.valueOf(n));
        Instant finished = NOW.minus(finishedAgo);
        Run run = new Run(id, Source.JENKINS, null, "deploy", PipelineKind.DEPLOY, String.valueOf(n), n,
                RunResult.FAILURE, null, null, null, null, null, null, finished.minusSeconds(60), finished, null,
                List.of());
        store.saveRun(run);
        store.saveFailures(id, List.of(new Failure(id, "s", null, new LogChunk(id, "s", 1, log),
                LogExcerpts.signature(log), Analysis.NONE, null, null)));
        return run;
    }

    private static Failure waitFor(InMemoryRunStore store, Run run, Predicate<Failure> done) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            Failure f = store.findFailures(run.id()).getFirst();
            if (done.test(f)) {
                return f;
            }
            Thread.sleep(20);
        }
        return store.findFailures(run.id()).getFirst();
    }

    @Test
    void 보낼_때_타임스탬프를_뺀다() {
        assertThat(LlmService.withoutTimestamps("2026-12-01T01:00:20.1234567Z a\n10:00:01 b\nc"))
                .isEqualTo("a\nb\nc");
    }

    @Test
    void 같은_오류는_다시_부르지_않고_하루_상한을_지킨다() {
        InMemoryRunStore store = new InMemoryRunStore(properties(1));
        LlmService service = new LlmService(properties(1), store, CLOCK, fake);
        Run first = run(store, 1, "10:00:01 boom at line 42 sha abcdef1234", Duration.ofDays(3));
        Run same = run(store, 2, "11:30:59 boom at line 43 sha 9876543fff", Duration.ofDays(3));
        Run other = run(store, 3, "totally different", Duration.ofDays(3));

        assertThat(service.analyze(first.id(), 0).outcome()).isEqualTo(LlmService.Outcome.ANALYZED);
        assertThat(service.analyze(first.id(), 0).outcome()).isEqualTo(LlmService.Outcome.ALREADY);
        assertThat(service.analyze(same.id(), 0).outcome()).isEqualTo(LlmService.Outcome.REUSED);
        assertThat(calls).hasValue(1);
        assertThat(store.findFailures(same.id()).getFirst().analysis()).isEqualTo(Analysis.DONE);

        assertThatThrownBy(() -> service.analyze(other.id(), 0)).isInstanceOf(LlmService.LimitExceeded.class);
        assertThat(service.status().remainingToday()).isZero();
    }

    @Test
    void 최근_실패는_자동으로_분석하고_오래된_실패는_버튼으로_남긴다() throws InterruptedException {
        InMemoryRunStore store = new InMemoryRunStore(properties(10));
        LlmService service = new LlmService(properties(10), store, CLOCK, fake);
        Run recent = run(store, 1, "boom", Duration.ofMinutes(5));
        Run old = run(store, 2, "boom old", Duration.ofDays(2));

        service.autoAnalyze(recent);
        service.autoAnalyze(old);

        Failure done = waitFor(store, recent, f -> f.analysis() == Analysis.DONE);
        assertThat(done.analysis()).isEqualTo(Analysis.DONE);
        assertThat(done.classification().keyLine()).isEqualTo("boom");
        assertThat(store.findFailures(old.id()).getFirst().analysis()).isEqualTo(Analysis.NONE);
        assertThat(calls).hasValue(1);

        // 같은 오류가 또 들어오면 부르지 않고 바로 재사용
        Run again = run(store, 3, "boom", Duration.ofMinutes(1));
        service.autoAnalyze(again);
        assertThat(store.findFailures(again.id()).getFirst().analysis()).isEqualTo(Analysis.DONE);
        assertThat(calls).hasValue(1);
    }

    @Test
    void 자동_분석이_실패하면_이유를_남기고_상한을_넘으면_건너뛴다() throws InterruptedException {
        InMemoryRunStore store = new InMemoryRunStore(properties(1));
        LlmService service = new LlmService(properties(1), store, CLOCK, fake);
        Run broken = run(store, 1, "will fail", Duration.ofMinutes(5));
        Run later = run(store, 2, "another error", Duration.ofMinutes(4));

        service.autoAnalyze(broken);
        Failure failed = waitFor(store, broken, f -> f.analysis() == Analysis.FAILED);
        assertThat(failed.analysis()).isEqualTo(Analysis.FAILED);
        assertThat(failed.analysisNote()).contains("500");

        service.autoAnalyze(later);
        Failure skipped = waitFor(store, later, f -> f.analysis() != Analysis.PENDING);
        assertThat(skipped.analysis()).isEqualTo(Analysis.NONE);
        assertThat(skipped.analysisNote()).contains("다 써서");
    }
}
