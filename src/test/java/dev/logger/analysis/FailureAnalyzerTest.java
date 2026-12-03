package dev.logger.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.logger.TestFixtures;
import dev.logger.model.Failure;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Source;
import dev.logger.model.Stage;

class FailureAnalyzerTest {

    private final FailureAnalyzer analyzer = new FailureAnalyzer(TestFixtures.properties(Map.of()));

    private static Run run(RunResult result, RunResult stageResult) {
        return new Run("r", Source.JENKINS, null, "deploy", PipelineKind.DEPLOY, "1", 1, result,
                null, null, null, null, null, null, null, null, null,
                List.of(new Stage("s", "클러스터 접속 확인", 0, stageResult, null, null, List.of())));
    }

    @Test
    void 실패한_단계의_오류_구간과_서명을_남긴다() {
        List<Failure> failures = analyzer.analyze(run(RunResult.FAILURE, RunResult.FAILURE),
                Map.of("s", "step 1\nstep 2\n##[error]Process completed with exit code 1.\ncleanup"));

        assertThat(failures).singleElement().satisfies(f -> {
            assertThat(f.excerpt().text()).contains("##[error]Process completed");
            assertThat(f.signature()).isNotBlank();
            assertThat(f.analysis()).isEqualTo(Failure.Analysis.NONE);
            assertThat(f.classification()).isNull();
        });
    }

    @Test
    void 건너뛴_실행은_로그에_오류_줄이_있을_때만_실패로_본다() {
        Run skipped = run(RunResult.NOT_BUILT, RunResult.SKIPPED);

        assertThat(analyzer.analyze(skipped, Map.of("s",
                "kubectl auth can-i\nerror: You must be logged in to the server\n배포를 건너뜁니다"))).hasSize(1);
        assertThat(analyzer.analyze(skipped, Map.of("s", "변경 없음\n배포를 건너뜁니다"))).isEmpty();
    }

    @Test
    void 같은_오류는_시각과_숫자가_달라도_서명이_같다() {
        assertThat(LogExcerpts.signature("2026-12-01T01:00:20.1Z boom at line 42 (abcdef1234)"))
                .isEqualTo(LogExcerpts.signature("2026-12-02T09:11:00.9Z boom at line 43 (9876543fff)"))
                .isNotEqualTo(LogExcerpts.signature("other"));
    }
}
