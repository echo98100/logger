package dev.logger.analysis.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import dev.logger.TestFixtures;
import dev.logger.config.LoggerProperties;
import dev.logger.model.Failure;
import dev.logger.model.Failure.Category;
import dev.logger.model.Failure.Classification;
import dev.logger.model.Failure.ClassifiedBy;
import dev.logger.model.LogChunk;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Source;
import dev.logger.store.InMemoryRunStore;

class LlmServiceTest {

    private final LoggerProperties properties = TestFixtures.properties(Map.of(
            "llm.enabled", "true", "llm.api-key", "k", "llm.max-calls-per-day", "1"));
    private final InMemoryRunStore store = new InMemoryRunStore(properties);
    private final AtomicInteger calls = new AtomicInteger();
    private final LlmAnalyzer fake = new LlmAnalyzer() {
        @Override
        public String provider() {
            return "fake";
        }

        @Override
        public Classification analyze(LlmPrompt.Input input) {
            calls.incrementAndGet();
            return new Classification(ClassifiedBy.LLM, null, Category.CODE, "t", "c", List.of(), 0.7, List.of());
        }
    };
    private final LlmService service = new LlmService(properties, store, Clock.systemUTC(), fake);

    private Run run(long n, String log) {
        String id = Run.idOf(Source.JENKINS, null, "deploy", String.valueOf(n));
        Run run = new Run(id, Source.JENKINS, null, "deploy", PipelineKind.DEPLOY, String.valueOf(n), n,
                RunResult.FAILURE, null, null, null, null, null, null, null, null, null, List.of());
        store.saveRun(run);
        store.saveFailures(id, List.of(new Failure(id, "s", null, new LogChunk(id, "s", 1, log), null)));
        return run;
    }

    @Test
    void 보낼_때_타임스탬프를_뺀다() {
        assertThat(LlmService.withoutTimestamps("2026-12-01T01:00:20.1234567Z a\n10:00:01 b\nc"))
                .isEqualTo("a\nb\nc");
    }

    @Test
    void 같은_오류는_다시_부르지_않고_하루_상한을_지킨다() {
        Run first = run(1, "10:00:01 boom at line 42 sha abcdef1234");
        Run same = run(2, "11:30:59 boom at line 43 sha 9876543fff");
        Run other = run(3, "totally different");

        assertThat(service.analyze(first.id(), 0).outcome()).isEqualTo(LlmService.Outcome.ANALYZED);
        assertThat(service.analyze(first.id(), 0).outcome()).isEqualTo(LlmService.Outcome.ALREADY);
        assertThat(service.analyze(same.id(), 0).outcome()).isEqualTo(LlmService.Outcome.REUSED);
        assertThat(calls).hasValue(1);
        assertThat(store.findFailures(same.id()).getFirst().classification().by()).isEqualTo(ClassifiedBy.LLM);

        assertThatThrownBy(() -> service.analyze(other.id(), 0)).isInstanceOf(LlmService.LimitExceeded.class);
        assertThat(service.status().remainingToday()).isZero();
    }
}
