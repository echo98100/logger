package dev.logger.collect.github;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import dev.logger.collect.Collector;
import dev.logger.config.LoggerProperties;
import dev.logger.ingest.RunIngestor;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Source;
import dev.logger.model.Stage;

/**
 * GitHub Actions 수집기 (REST API polling).
 * <ol>
 *   <li>저장소마다 최근 실행 목록</li>
 *   <li>새로 보이거나 바뀐 실행만 job·step 조회</li>
 *   <li>실패한 job 의 로그만 내려받는다 (성공한 job 로그는 원본 링크로)</li>
 * </ol>
 */
@Component
public class GitHubActionsCollector implements Collector {

    private static final Logger log = LoggerFactory.getLogger(GitHubActionsCollector.class);

    private final LoggerProperties.GitHub config;
    private final GitHubClient client;
    private final RunIngestor ingestor;
    /** run id → 마지막으로 처리한 updated_at (바뀐 실행만 다시 처리) */
    private final Map<Long, String> seen = new ConcurrentHashMap<>();

    public GitHubActionsCollector(LoggerProperties properties, GitHubClient client, RunIngestor ingestor) {
        this.config = properties.github();
        this.client = client;
        this.ingestor = ingestor;
    }

    @Override
    public String name() {
        return "github-actions";
    }

    @Override
    public boolean enabled() {
        return config.enabled();
    }

    @Override
    public Duration pollInterval() {
        return config.pollInterval();
    }

    @Override
    public void collect() {
        for (LoggerProperties.Repository repo : config.repositories()) {
            try {
                collect(repo);
            } catch (RestClientException e) {
                log.warn("github-actions: {} 수집 실패 ({})", repo.fullName(), e.getMessage());
            }
        }
    }

    void collect(LoggerProperties.Repository repo) {
        JsonNode runs = client.listRuns(repo.owner(), repo.name(), config.maxRunsPerPoll()).path("workflow_runs");
        int processed = 0;
        for (JsonNode run : runs) {
            String file = workflowFile(run.path("path").asText());
            if (!repo.workflows().isEmpty() && !repo.workflows().contains(file)) {
                continue;
            }
            long id = run.path("id").asLong();
            String updated = run.path("updated_at").asText() + "#" + run.path("run_attempt").asInt();
            if (updated.equals(seen.get(id))) {
                continue;
            }
            process(repo, file, run);
            seen.put(id, updated);
            processed++;
        }
        if (processed > 0) {
            log.info("github-actions: {} 실행 {}개 갱신", repo.fullName(), processed);
        }
    }

    private void process(LoggerProperties.Repository repo, String file, JsonNode run) {
        long runId = run.path("id").asLong();
        JsonNode jobs = client.listJobs(repo.owner(), repo.name(), runId).path("jobs");
        List<Stage> stages = new ArrayList<>();
        Map<String, String> logs = new LinkedHashMap<>();
        int order = 0;
        for (JsonNode job : jobs) {
            Stage stage = toStage(job, order++);
            stages.add(stage);
            if (stage.result().isFailure()) {
                String text = client.jobLog(repo.owner(), repo.name(), job.path("id").asLong());
                if (text != null) {
                    logs.put(stage.id(), text);
                }
            }
        }
        ingestor.ingest(toRun(repo, file, run, stages), logs);
    }

    static Run toRun(LoggerProperties.Repository repo, String file, JsonNode run, List<Stage> stages) {
        String event = text(run, "event");
        PipelineKind kind = repo.kinds().getOrDefault(file,
                "pull_request".equals(event) ? PipelineKind.CHECK : PipelineKind.OTHER);
        RunResult result = result(text(run, "status"), text(run, "conclusion"));
        String externalId = run.path("id").asText();
        String pipeline = text(run, "name") != null ? text(run, "name") : file;
        String sha = text(run, "head_sha");
        return new Run(
                Run.idOf(Source.GITHUB_ACTIONS, repo.fullName(), pipeline, externalId),
                Source.GITHUB_ACTIONS, repo.fullName(), pipeline, kind, externalId,
                run.path("run_number").asLong(), result, sha, sha,
                text(run, "head_branch"), event,
                text(run.path("triggering_actor"), "login") != null
                        ? text(run.path("triggering_actor"), "login") : text(run.path("actor"), "login"),
                text(run, "display_title"),
                instant(run, "run_started_at"),
                result == RunResult.RUNNING ? null : instant(run, "updated_at"),
                text(run, "html_url"),
                stages);
    }

    static Stage toStage(JsonNode job, int order) {
        List<Stage> steps = new ArrayList<>();
        int i = 0;
        for (JsonNode step : job.path("steps")) {
            steps.add(new Stage(step.path("number").asText(), text(step, "name"), i++,
                    result(text(step, "status"), text(step, "conclusion")),
                    instant(step, "started_at"), instant(step, "completed_at"), List.of()));
        }
        return new Stage(job.path("id").asText(), text(job, "name"), order,
                result(text(job, "status"), text(job, "conclusion")),
                instant(job, "started_at"), instant(job, "completed_at"), steps);
    }

    /** GHA status·conclusion → 공통 결과 */
    static RunResult result(String status, String conclusion) {
        if (status != null && !"completed".equals(status)) {
            return RunResult.RUNNING;
        }
        if (conclusion == null) {
            return RunResult.UNKNOWN;
        }
        return switch (conclusion) {
            case "success", "neutral" -> RunResult.SUCCESS;
            case "failure", "timed_out", "startup_failure" -> RunResult.FAILURE;
            case "cancelled" -> RunResult.CANCELLED;
            case "skipped" -> RunResult.SKIPPED;
            default -> RunResult.UNKNOWN;
        };
    }

    /** ".github/workflows/ci.yml@refs/heads/main" → "ci.yml" */
    static String workflowFile(String path) {
        int at = path.indexOf('@');
        String withoutRef = at >= 0 ? path.substring(0, at) : path;
        return withoutRef.substring(withoutRef.lastIndexOf('/') + 1);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asText();
    }

    private static Instant instant(JsonNode node, String field) {
        String value = text(node, field);
        return value == null ? null : Instant.parse(value);
    }
}
