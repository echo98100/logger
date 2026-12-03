package dev.logger.collect.jenkins;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import dev.logger.TestFixtures;
import dev.logger.config.LoggerProperties;
import dev.logger.ingest.TraceResolver;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Source;
import dev.logger.store.InMemoryRunStore;

class JenkinsMapperTest {

    static final String BUILD = """
            {"number": 142, "url": "http://jenkins.test/job/team/job/deploy/142/", "result": "FAILURE",
             "building": false, "timestamp": 1764550000000, "duration": 330000,
             "description": "변경 있음 → 배포",
             "actions": [{}, {"causes": [{"_class": "hudson.triggers.SCMTrigger$SCMTriggerCause",
                                          "shortDescription": "Started by an SCM change"}]}],
             "changeSets": [{"items": [{"commitId": "8c2d4f1aa", "msg": "deploy: backend 5c41d0e",
                                        "author": {"fullName": "github-actions[bot]"}}]}]}
            """;

    static final String STAGES = """
            {"stages": [
              {"id": "6", "name": "클러스터 접속 확인", "status": "SUCCESS", "startTimeMillis": 1764550001000, "durationMillis": 3000},
              {"id": "21", "name": "기동 확인", "status": "FAILED", "startTimeMillis": 1764550010000, "durationMillis": 300000},
              {"id": "30", "name": "정리", "status": "NOT_EXECUTED"}
            ]}
            """;

    static final String CONSOLE = """
            Started by an SCM change
            [Pipeline] { (클러스터 접속 확인)
            + kubectl auth can-i patch deployments
            yes
            [Pipeline] }
            [Pipeline] { (기동 확인)
            + kubectl rollout status deployment/backend --timeout=300s
            error: deployment "backend" exceeded its progress deadline
            [Pipeline] }
            """;

    @Test
    void 빌드_단계_콘솔을_공통_모델로_바꾸고_앱_커밋에_잇는다() throws Exception {
        ObjectMapper json = new ObjectMapper();
        LoggerProperties properties = TestFixtures.properties(Map.of(
                "correlation.deploy-commit-message", "deploy: .* (?<sha>[0-9a-f]{7,40})$"));
        InMemoryRunStore store = new InMemoryRunStore(properties);
        String full = "5c41d0e9f0a1b2c3d4e5f60718293a4b5c6d7e8f";
        store.saveRun(new Run(Run.idOf(Source.GITHUB_ACTIONS, "acme/shop", "Build", "1"), Source.GITHUB_ACTIONS,
                "acme/shop", "Build", PipelineKind.BUILD, "1", 1, RunResult.SUCCESS, full, full, "main", "push",
                "kim", null, null, null, null, null));
        TraceResolver traces = new TraceResolver(properties, store);

        JsonNode build = json.readTree(BUILD);
        JenkinsMapper.Mapped mapped = JenkinsMapper.map("team/deploy", PipelineKind.DEPLOY, build,
                json.readTree(STAGES), CONSOLE, null, traces);

        Run run = mapped.run();
        assertThat(run.result()).isEqualTo(RunResult.FAILURE);
        assertThat(run.event()).isEqualTo("scm");
        assertThat(run.actor()).isEqualTo("github-actions[bot]");
        assertThat(run.commitSha()).isEqualTo("8c2d4f1aa");
        assertThat(run.traceSha()).isEqualTo(full);   // 짧은 sha → 저장된 실행의 전체 sha
        assertThat(run.stages()).extracting(s -> s.result())
                .containsExactly(RunResult.SUCCESS, RunResult.FAILURE, RunResult.SKIPPED);
        assertThat(mapped.logs()).containsOnlyKeys("6", "21");
        assertThat(mapped.logs().get("6")).startsWith("Started by an SCM change");
        assertThat(mapped.logs().get("21")).contains("exceeded its progress deadline");
    }

    @Test
    void 앞_단계_실패로_건너뛴_단계는_wfapi_가_FAILED_라도_건너뜀으로() throws Exception {
        ObjectMapper json = new ObjectMapper();
        String stages = """
                {"stages": [
                  {"id": "15", "name": "설정 검사", "status": "FAILED", "startTimeMillis": 1764550001000, "durationMillis": 449},
                  {"id": "20", "name": "배포", "status": "FAILED", "startTimeMillis": 1764550002000, "durationMillis": 126}
                ]}
                """;
        String console = """
                [2026-12-03T06:58:33.388Z] [Pipeline] { (설정 검사)
                [2026-12-03T06:58:33.743Z] FileNotFoundError: [Errno 2] No such file or directory: 'config/app.json'
                [Pipeline] }
                [Pipeline] { (배포)
                [2026-12-03T06:58:33.889Z] Stage "배포" skipped due to earlier failure(s)
                [Pipeline] }
                """;
        JenkinsMapper.Mapped mapped = JenkinsMapper.map("test", PipelineKind.OTHER, json.readTree(BUILD),
                json.readTree(stages), console, "FAILURE", null);

        assertThat(mapped.run().stages()).extracting(s -> s.result())
                .containsExactly(RunResult.FAILURE, RunResult.SKIPPED);
        assertThat(mapped.run().stages().get(1).startedAt()).isNull();
    }

    @Test
    void 단계_정보가_없으면_콘솔_하나로() throws Exception {
        JsonNode build = new ObjectMapper().readTree(BUILD);
        JenkinsMapper.Mapped mapped = JenkinsMapper.map("deploy", PipelineKind.OTHER, build, null, CONSOLE, null, null);
        assertThat(mapped.run().stages()).singleElement().extracting(s -> s.id()).isEqualTo("console");
        assertThat(mapped.logs()).containsKey("console");
    }

    @Test
    void url_에서_잡_이름() {
        assertThat(JenkinsMapper.jobFromUrl("http://j/job/team/job/deploy/142/")).isEqualTo("team/deploy");
        assertThat(JenkinsMapper.jobFromUrl("http://j/job/deploy/7/")).isEqualTo("deploy");
        assertThat(JenkinsClient.jobPath("team/deploy")).isEqualTo("/job/team/job/deploy");
    }
}
