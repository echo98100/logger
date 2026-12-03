package dev.logger.collect.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URI;
import java.time.Clock;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import dev.logger.TestFixtures;
import dev.logger.analysis.FailureAnalyzer;
import dev.logger.analysis.SecretMasker;
import dev.logger.analysis.llm.LlmService;
import dev.logger.config.LoggerProperties;
import dev.logger.ingest.RunIngestor;
import dev.logger.insight.RunInsights;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.store.InMemoryRunStore;

class GitHubActionsCollectorTest {

    private static final String API = "https://api.github.test";

    private LoggerProperties properties;
    private MockRestServiceServer apiServer;
    private MockRestServiceServer downloadServer;
    private InMemoryRunStore store;
    private GitHubActionsCollector collector;

    @BeforeEach
    void setUp() {
        properties = TestFixtures.properties(Map.of(
                "github.token", "test-token",
                "github.api-url", API,
                "github.repositories[0].owner", "acme",
                "github.repositories[0].name", "shop",
                "github.repositories[0].workflows[0]", "ci.yml",
                "github.repositories[0].kinds.ci.yml", "CHECK"));
        RestClient.Builder apiBuilder = RestClient.builder();
        RestClient.Builder downloadBuilder = RestClient.builder();
        apiServer = MockRestServiceServer.bindTo(apiBuilder).build();
        downloadServer = MockRestServiceServer.bindTo(downloadBuilder).build();
        GitHubClient client = new GitHubClient(properties.github(), apiBuilder, downloadBuilder);
        store = new InMemoryRunStore(properties);
        SecretMasker masker = new SecretMasker(properties);
        RunIngestor ingestor = new RunIngestor(store, masker, new FailureAnalyzer(properties),
                new LlmService(properties, store, Clock.systemUTC(), null));
        collector = new GitHubActionsCollector(properties, client, ingestor);
    }

    private static final String RUNS = """
            {"workflow_runs": [
              {"id": 501, "name": "Backend CI", "path": ".github/workflows/ci.yml", "run_number": 12, "run_attempt": 1,
               "event": "pull_request", "status": "completed", "conclusion": "failure",
               "head_sha": "5c41d0e9f0a1b2c3d4e5f60718293a4b5c6d7e8f", "head_branch": "feature/refund",
               "display_title": "환불 API 추가", "html_url": "https://github.com/acme/shop/actions/runs/501",
               "run_started_at": "2026-12-01T01:00:00Z", "updated_at": "2026-12-01T01:02:00Z",
               "actor": {"login": "park"}, "triggering_actor": {"login": "park"}},
              {"id": 502, "name": "Docs", "path": ".github/workflows/docs.yml", "run_number": 3, "run_attempt": 1,
               "event": "push", "status": "completed", "conclusion": "success",
               "run_started_at": "2026-12-01T01:00:00Z", "updated_at": "2026-12-01T01:01:00Z"}
            ]}
            """;

    private static final String JOBS = """
            {"jobs": [
              {"id": 9001, "name": "build", "status": "completed", "conclusion": "failure",
               "started_at": "2026-12-01T01:00:05Z", "completed_at": "2026-12-01T01:01:50Z",
               "steps": [
                 {"number": 1, "name": "Set up job", "status": "completed", "conclusion": "success",
                  "started_at": "2026-12-01T01:00:05Z", "completed_at": "2026-12-01T01:00:07Z"},
                 {"number": 4, "name": "Build with Gradle", "status": "completed", "conclusion": "failure",
                  "started_at": "2026-12-01T01:00:20Z", "completed_at": "2026-12-01T01:01:40Z"}
               ]}
            ]}
            """;

    private static final String LOG = """
            2026-12-01T01:00:20.0000000Z ##[group]Run ./gradlew build
            2026-12-01T01:00:20.0000000Z env: GH_TOKEN ghp_abcdefghijklmnopqrstuvwxyz0123456789
            2026-12-01T01:00:20.0000000Z ##[endgroup]
            2026-12-01T01:01:30.0000000Z OrderServiceTest > 주문_취소() FAILED
            2026-12-01T01:01:39.0000000Z ##[error]Process completed with exit code 1.
            """;

    @Test
    void 실패한_실행을_수집해_로그를_가리고_규칙으로_분류한다() {
        apiServer.expect(requestTo(API + "/repos/acme/shop/actions/runs?per_page=20"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-token"))
                .andRespond(withSuccess(RUNS, MediaType.APPLICATION_JSON));
        apiServer.expect(requestTo(API + "/repos/acme/shop/actions/runs/501/jobs?per_page=100"))
                .andRespond(withSuccess(JOBS, MediaType.APPLICATION_JSON));
        apiServer.expect(requestTo(API + "/repos/acme/shop/actions/jobs/9001/logs"))
                .andRespond(withStatus(HttpStatus.FOUND).location(URI.create("https://blob.test/log?sig=x")));
        downloadServer.expect(requestTo("https://blob.test/log?sig=x"))
                .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andRespond(withSuccess(LOG, MediaType.TEXT_PLAIN));

        collector.collect();

        apiServer.verify();
        downloadServer.verify();
        Run run = store.allRuns().getFirst();
        assertThat(store.countRuns()).isEqualTo(1);   // docs.yml 은 대상 아님
        assertThat(run.pipeline()).isEqualTo("Backend CI");
        assertThat(run.kind()).isEqualTo(PipelineKind.CHECK);
        assertThat(run.result()).isEqualTo(RunResult.FAILURE);
        assertThat(run.actor()).isEqualTo("park");
        assertThat(run.traceSha()).isEqualTo(run.commitSha());
        assertThat(run.stages().getFirst().children()).hasSize(2);

        String log = store.findLog(run.id(), "9001").orElseThrow();
        assertThat(log).doesNotContain("ghp_abc").contains("***");

        var failure = store.findFailures(run.id()).getFirst();
        assertThat(failure.stepName()).isEqualTo("Build with Gradle");
        assertThat(failure.classification()).isNull();   // LLM 이 꺼져 있으면 분석 없이 오류 구간만
        assertThat(failure.analysis()).isEqualTo(dev.logger.model.Failure.Analysis.NONE);
        assertThat(failure.excerpt().text()).contains("주문_취소() FAILED");

        // 두 번째 수집: 바뀐 실행이 없으면 job·로그를 다시 부르지 않는다
        apiServer.reset();
        apiServer.expect(requestTo(API + "/repos/acme/shop/actions/runs?per_page=20"))
                .andRespond(withSuccess(RUNS, MediaType.APPLICATION_JSON));
        collector.collect();
        apiServer.verify();

        assertThat(new RunInsights(store, Clock.systemUTC()).overview().stats().failingPipelines()).isEqualTo(1);
    }

    @Test
    void 결과_변환() {
        assertThat(GitHubActionsCollector.result("in_progress", null)).isEqualTo(RunResult.RUNNING);
        assertThat(GitHubActionsCollector.result("completed", "timed_out")).isEqualTo(RunResult.FAILURE);
        assertThat(GitHubActionsCollector.result("completed", "cancelled")).isEqualTo(RunResult.CANCELLED);
        assertThat(GitHubActionsCollector.workflowFile(".github/workflows/ci.yml@refs/heads/main")).isEqualTo("ci.yml");
    }
}
