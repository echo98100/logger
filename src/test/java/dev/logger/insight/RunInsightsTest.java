package dev.logger.insight;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import dev.logger.TestFixtures;
import dev.logger.insight.Views.Overview;
import dev.logger.insight.Views.PipelineStatus;
import dev.logger.insight.Views.RunDetail;
import dev.logger.model.Failure;
import dev.logger.model.Failure.Category;
import dev.logger.model.Failure.Classification;
import dev.logger.model.Failure.ClassifiedBy;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Source;
import dev.logger.store.InMemoryRunStore;

class RunInsightsTest {

    private static final Instant NOW = Instant.parse("2026-11-29T12:00:00Z");

    private InMemoryRunStore store;
    private RunInsights insights;

    @BeforeEach
    void setUp() {
        store = new InMemoryRunStore(TestFixtures.properties(100, DataSize.ofMegabytes(2)));
        insights = new RunInsights(store, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private Run run(String pipeline, long number, RunResult result, String traceSha, int minutesAgo) {
        String id = Run.idOf(Source.GITHUB_ACTIONS, "org/app", pipeline, String.valueOf(number));
        Run run = new Run(id, Source.GITHUB_ACTIONS, "org/app", pipeline, PipelineKind.CHECK, String.valueOf(number),
                number, result, traceSha, traceSha, "main", "push", "dev", null,
                NOW.minusSeconds(minutesAgo * 60L), null, null, List.of());
        store.saveRun(run);
        return run;
    }

    private void fail(Run run, String ruleId) {
        Classification c = ruleId == null ? null
                : new Classification(ClassifiedBy.RULE, ruleId, Category.INFRA, "t", "c", List.of(), 1.0, List.of());
        store.saveFailures(run.id(), List.of(new Failure(run.id(), "s", null, null, c)));
    }

    @Test
    void 연속_실패_횟수와_시작_시각을_센다_실행_중인_최신_실행은_건너뛴다() {
        run("ci", 1, RunResult.SUCCESS, "a", 50);
        Run second = run("ci", 2, RunResult.FAILURE, "b", 40);
        run("ci", 3, RunResult.FAILURE, "c", 30);
        run("ci", 4, RunResult.RUNNING, "d", 1);
        run("other", 1, RunResult.SUCCESS, "e", 5);

        Overview overview = insights.overview();

        PipelineStatus ci = overview.pipelines().getFirst();
        assertThat(ci.pipeline()).isEqualTo("ci");
        assertThat(ci.consecutiveProblems()).isEqualTo(2);
        assertThat(ci.problemSince()).isEqualTo(second.startedAt());
        assertThat(overview.pipelines().get(1).consecutiveProblems()).isZero();
        assertThat(overview.stats().failingPipelines()).isEqualTo(1);
        assertThat(overview.recentProblems()).hasSize(2);
    }

    @Test
    void 결과가_실패가_아니어도_실패_분석이_있으면_문제로_보고_이후_성공을_찾는다() {
        Run skipped = run("deploy", 1, RunResult.NOT_BUILT, null, 30);
        fail(skipped, "token-expired");
        Run firstSuccess = run("deploy", 2, RunResult.SUCCESS, "x", 20);
        run("deploy", 3, RunResult.SUCCESS, "y", 10);

        RunDetail detail = insights.detail(skipped.id()).orElseThrow();

        assertThat(detail.problem()).isTrue();
        assertThat(detail.resolvedBy()).isEqualTo(firstSuccess);
        assertThat(detail.latestOfPipeline().number()).isEqualTo(3);
    }

    @Test
    void 같은_규칙으로_실패한_다른_실행과_같은_커밋의_흐름을_묶는다() {
        Run build = run("build", 1, RunResult.SUCCESS, "abc123", 20);
        Run deploy1 = run("deploy", 1, RunResult.FAILURE, "abc123", 15);
        Run deploy2 = run("deploy", 2, RunResult.FAILURE, "abc123", 5);
        run("deploy", 3, RunResult.FAILURE, "zzz999", 1);
        fail(deploy1, "flyway");
        fail(deploy2, "flyway");

        RunDetail detail = insights.detail(deploy1.id()).orElseThrow();

        assertThat(detail.recurrences()).extracting(item -> item.run().id()).containsExactly(deploy2.id());
        assertThat(detail.trace()).extracting(item -> item.run().id())
                .containsExactly(build.id(), deploy1.id(), deploy2.id());
        assertThat(insights.commit("abc1").orElseThrow().sha()).isEqualTo("abc123");
        assertThat(insights.commit("fff")).isEmpty();
    }
}
