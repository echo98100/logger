package dev.logger.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import dev.logger.TestFixtures;
import dev.logger.model.Failure.Category;
import dev.logger.model.Source;

class RuleEngineTest {

    private final RuleEngine engine = new RuleEngine(TestFixtures.properties(Map.of()));

    private Optional<RuleEngine.Match> classify(Source source, String stage, String log) {
        return engine.classify(source, stage, log.lines().toList());
    }

    @Test
    void 기본_규칙이_읽히고_이름있는_그룹을_문장에_넣는다() {
        assertThat(engine.size()).isGreaterThan(20);

        RuleEngine.Match match = classify(Source.GITHUB_ACTIONS, "build › Build with Gradle", """
                > Task :test

                OrderServiceTest > 주문_취소_시_재고를_복구한다() FAILED
                    org.opentest4j.AssertionFailedError: expected: <10> but was: <9>
                ##[error]Process completed with exit code 1.
                """).orElseThrow();

        assertThat(match.classification().ruleId()).isEqualTo("gradle-test-failed");
        assertThat(match.classification().category()).isEqualTo(Category.CODE);
        assertThat(match.classification().title()).isEqualTo("테스트 실패: OrderServiceTest > 주문_취소_시_재고를_복구한다()");
        assertThat(match.classification().fix().getFirst().command()).isEqualTo("./gradlew test --tests '*OrderServiceTest'");
        assertThat(match.line()).isEqualTo(2);
    }

    @Test
    void 구체적인_규칙이_먼저_맞는다() {
        String log = """
                backend-7d9c   0/1   CrashLoopBackOff   5   5m
                Migration checksum mismatch for migration version 7
                """;
        assertThat(classify(Source.JENKINS, "기동 확인", log).orElseThrow().classification().ruleId())
                .isEqualTo("flyway-checksum-mismatch");
        assertThat(classify(Source.JENKINS, "기동 확인", "pod x CrashLoopBackOff").orElseThrow()
                .classification().ruleId()).isEqualTo("crash-loop-backoff");
    }

    @Test
    void 인프라_문제를_구분한다() {
        RuleEngine.Match match = classify(Source.JENKINS, "클러스터 접속 확인",
                "error: You must be logged in to the server (the server has asked for the client to provide credentials)")
                .orElseThrow();
        assertThat(match.classification().category()).isEqualTo(Category.INFRA);
    }

    @Test
    void 사용자_규칙은_출처와_단계_조건을_지킨다() {
        RuleEngine custom = new RuleEngine(List.of(new Rule("only-deploy", "jenkins", "배포", List.of("boom"),
                Category.CONFIG, "터짐", null, null, null)));
        assertThat(custom.classify(Source.JENKINS, "배포", List.of("boom"))).isPresent();
        assertThat(custom.classify(Source.JENKINS, "검사", List.of("boom"))).isEmpty();
        assertThat(custom.classify(Source.GITHUB_ACTIONS, "배포", List.of("boom"))).isEmpty();
    }

    @Test
    void 모르는_실패는_분류하지_않는다() {
        assertThat(classify(Source.GITHUB_ACTIONS, "build", "something odd happened\nexit 3")).isEmpty();
    }
}
