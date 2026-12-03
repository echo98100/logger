package dev.logger.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import dev.logger.TestFixtures;
import dev.logger.model.Failure;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Source;

class InMemoryRunStoreTest {

    private static Run run(Source source, long number, RunResult result, String sha, Instant startedAt) {
        String id = Run.idOf(source, "org/repo", "ci", String.valueOf(number));
        return new Run(id, source, "org/repo", "ci", PipelineKind.CHECK, String.valueOf(number), number, result,
                sha, sha, "main", "push", "dev", null, startedAt, null, null, List.of());
    }

    @Test
    void 최근_시작한_순서로_조건에_맞는_실행만_돌려준다() {
        InMemoryRunStore store = new InMemoryRunStore(TestFixtures.properties(100, DataSize.ofMegabytes(2)));
        Instant now = Instant.parse("2026-11-29T00:00:00Z");
        Run old = run(Source.GITHUB_ACTIONS, 1, RunResult.FAILURE, "aaaaaaa111", now.minusSeconds(60));
        Run recent = run(Source.GITHUB_ACTIONS, 2, RunResult.SUCCESS, "bbbbbbb222", now);
        Run jenkins = run(Source.JENKINS, 3, RunResult.FAILURE, "aaaaaaa111", now.minusSeconds(30));
        store.saveRun(old);
        store.saveRun(recent);
        store.saveRun(jenkins);

        assertThat(store.listRuns(RunQuery.all())).containsExactly(recent, jenkins, old);
        assertThat(store.listRuns(new RunQuery(null, RunResult.FAILURE, null, 0))).containsExactly(jenkins, old);
        assertThat(store.listRuns(new RunQuery(Source.JENKINS, null, null, 0))).containsExactly(jenkins);
        assertThat(store.listRuns(new RunQuery(null, null, "aaaaaaa", 0))).containsExactly(jenkins, old);
        assertThat(store.listRuns(new RunQuery(null, null, null, 1))).containsExactly(recent);
    }

    @Test
    void 같은_id_로_저장하면_덮어쓴다() {
        InMemoryRunStore store = new InMemoryRunStore(TestFixtures.properties(100, DataSize.ofMegabytes(2)));
        Instant now = Instant.now();
        store.saveRun(run(Source.JENKINS, 7, RunResult.RUNNING, null, now));
        store.saveRun(run(Source.JENKINS, 7, RunResult.SUCCESS, null, now));

        assertThat(store.countRuns()).isEqualTo(1);
        assertThat(store.listRuns(RunQuery.all())).singleElement()
                .extracting(Run::result).isEqualTo(RunResult.SUCCESS);
    }

    @Test
    void 로그가_한도를_넘으면_줄_단위로_뒤쪽을_남긴다() {
        InMemoryRunStore store = new InMemoryRunStore(TestFixtures.properties(100, DataSize.ofBytes(100)));
        StringBuilder log = new StringBuilder();
        for (int i = 1; i <= 50; i++) {
            log.append("line ").append(i).append('\n');
        }

        store.saveLog("run", "stage", log.toString());

        String saved = store.findLog("run", "stage").orElseThrow();
        assertThat(saved).startsWith(InMemoryRunStore.TRUNCATED_MARKER).endsWith("line 50\n");
        assertThat(saved.length()).isLessThanOrEqualTo(100);
        assertThat(saved.substring(InMemoryRunStore.TRUNCATED_MARKER.length())).startsWith("line ");
    }

    @Test
    void 실행이_밀려나면_그_실행의_로그와_실패_분석도_지운다() {
        InMemoryRunStore store = new InMemoryRunStore(TestFixtures.properties(1, DataSize.ofMegabytes(2)));
        Run first = run(Source.JENKINS, 1, RunResult.FAILURE, null, Instant.now());
        store.saveRun(first);
        store.saveLog(first.id(), "s1", "boom");
        store.saveFailures(first.id(), List.of(new Failure(first.id(), "s1", null, null, null, null, null, null)));

        store.saveRun(run(Source.JENKINS, 2, RunResult.SUCCESS, null, Instant.now()));
        store.saveRun(run(Source.JENKINS, 3, RunResult.SUCCESS, null, Instant.now()));
        store.findRun("warm-up");  // Caffeine 의 크기 정리를 진행시킨다

        assertThat(store.countRuns()).isEqualTo(1);
        assertThat(store.findLog(first.id(), "s1")).isEmpty();
        assertThat(store.findFailures(first.id())).isEmpty();
    }
}
