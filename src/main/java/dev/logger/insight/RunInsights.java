package dev.logger.insight;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import dev.logger.insight.Views.CommitTrace;
import dev.logger.insight.Views.Overview;
import dev.logger.insight.Views.PipelineStatus;
import dev.logger.insight.Views.RunDetail;
import dev.logger.insight.Views.RunItem;
import dev.logger.insight.Views.Stats;
import dev.logger.model.Failure;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.store.RunStore;

/**
 * 저장된 실행을 엮어서 "지금 뭐가 깨져 있나, 해결됐나, 반복되나, 내 커밋은 어디까지 갔나" 를 계산한다.
 * 메모리 저장(최대 수천 건)을 전제로 매번 전체를 훑는다.
 */
@Service
public class RunInsights {

    static final int STATS_WINDOW_HOURS = 24;
    static final int RECENT_PROBLEMS = 12;
    static final int RECURRENCES = 10;

    private static final Comparator<Run> OLDEST_FIRST = Comparator
            .comparing(Run::startedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(Run::id);

    private final RunStore store;
    private final Clock clock;

    public RunInsights(RunStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    public Overview overview() {
        Snapshot snapshot = snapshot();
        Instant since = clock.instant().minus(Duration.ofHours(STATS_WINDOW_HOURS));

        List<PipelineStatus> pipelines = snapshot.byPipeline.values().stream()
                .map(runs -> pipelineStatus(snapshot, runs))
                .sorted(Comparator.comparing((PipelineStatus p) -> p.consecutiveProblems() == 0)
                        .thenComparing(p -> p.latest().run().startedAt(),
                                Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        List<RunItem> recentProblems = snapshot.runs.stream()
                .filter(snapshot::isProblem)
                .limit(RECENT_PROBLEMS)
                .map(snapshot::item)
                .toList();

        List<Run> inWindow = snapshot.runs.stream()
                .filter(run -> run.startedAt() != null && run.startedAt().isAfter(since))
                .toList();
        Stats stats = new Stats(
                STATS_WINDOW_HOURS,
                inWindow.size(),
                (int) inWindow.stream().filter(snapshot::isProblem).count(),
                (int) pipelines.stream().filter(p -> p.consecutiveProblems() > 0).count());

        return new Overview(stats, recentProblems, pipelines);
    }

    public Optional<RunDetail> detail(String runId) {
        return store.findRun(runId).map(run -> {
            Snapshot snapshot = snapshot();
            List<Run> pipelineRuns = snapshot.byPipeline.getOrDefault(run.pipelineKey(), List.of(run));
            Run latest = pipelineRuns.getFirst();
            return new RunDetail(
                    run,
                    snapshot.failures(run),
                    snapshot.isProblem(run),
                    snapshot.resolvedBy(run),
                    latest.id().equals(run.id()) ? null : latest,
                    recurrences(snapshot, run),
                    trace(snapshot, run));
        });
    }

    public Optional<CommitTrace> commit(String shaPrefix) {
        String prefix = shaPrefix.toLowerCase(Locale.ROOT);
        Snapshot snapshot = snapshot();
        List<Run> matched = snapshot.runs.stream()
                .filter(run -> startsWith(run.traceSha(), prefix) || startsWith(run.commitSha(), prefix))
                .sorted(OLDEST_FIRST)
                .toList();
        if (matched.isEmpty()) {
            return Optional.empty();
        }
        Run first = matched.getFirst();
        String sha = startsWith(first.traceSha(), prefix) ? first.traceSha() : first.commitSha();
        return Optional.of(new CommitTrace(sha, matched.stream().map(snapshot::item).toList()));
    }

    private PipelineStatus pipelineStatus(Snapshot snapshot, List<Run> runs) {
        int streak = 0;
        Instant since = null;
        for (Run run : runs) {
            if (run.result() == RunResult.RUNNING) {
                if (streak == 0) {
                    continue;   // 실행 중인 최신 실행은 건너뛰고 직전 결과로 판단
                }
                break;
            }
            if (!snapshot.isProblem(run)) {
                break;
            }
            streak++;
            since = run.startedAt();
        }
        Run latest = runs.getFirst();
        return new PipelineStatus(latest.source(), latest.repository(), latest.pipeline(), latest.kind(),
                snapshot.item(latest), streak, since);
    }

    private List<RunItem> recurrences(Snapshot snapshot, Run run) {
        Set<String> ruleIds = ruleIds(snapshot.failures(run));
        if (ruleIds.isEmpty()) {
            return List.of();
        }
        return snapshot.runs.stream()
                .filter(other -> !other.id().equals(run.id()))
                .filter(other -> ruleIds(snapshot.failures(other)).stream().anyMatch(ruleIds::contains))
                .limit(RECURRENCES)
                .map(snapshot::item)
                .toList();
    }

    private List<RunItem> trace(Snapshot snapshot, Run run) {
        if (run.traceSha() == null) {
            return List.of();
        }
        return snapshot.runs.stream()
                .filter(other -> run.traceSha().equals(other.traceSha()))
                .sorted(OLDEST_FIRST)
                .map(snapshot::item)
                .toList();
    }

    private static Set<String> ruleIds(List<Failure> failures) {
        return failures.stream()
                .map(Failure::classification)
                .filter(Objects::nonNull)
                .map(Failure.Classification::ruleId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private static boolean startsWith(String value, String prefix) {
        return value != null && value.startsWith(prefix);
    }

    private Snapshot snapshot() {
        return new Snapshot(store);
    }

    /** 한 번의 요청 동안 쓰는 저장소 사본 (실패 조회를 캐시). */
    private static final class Snapshot {

        final List<Run> runs;
        final Map<String, List<Run>> byPipeline;
        private final RunStore store;
        private final Map<String, List<Failure>> failureCache = new HashMap<>();

        Snapshot(RunStore store) {
            this.store = store;
            this.runs = store.allRuns();
            this.byPipeline = runs.stream()
                    .collect(Collectors.groupingBy(Run::pipelineKey, LinkedHashMap::new, Collectors.toList()));
        }

        List<Failure> failures(Run run) {
            return failureCache.computeIfAbsent(run.id(), store::findFailures);
        }

        boolean isProblem(Run run) {
            if (run.result() == RunResult.RUNNING) {
                return false;
            }
            return run.result().isFailure() || !failures(run).isEmpty();
        }

        /** 같은 파이프라인에서 이 실행 이후 처음 성공한 실행. */
        Run resolvedBy(Run run) {
            if (!isProblem(run) || run.startedAt() == null) {
                return null;
            }
            List<Run> pipelineRuns = byPipeline.getOrDefault(run.pipelineKey(), List.of());
            Run found = null;
            for (Run other : pipelineRuns) {   // 최근 → 과거 순
                if (other.startedAt() == null || !other.startedAt().isAfter(run.startedAt())) {
                    break;
                }
                if (other.result() == RunResult.SUCCESS) {
                    found = other;
                }
            }
            return found;
        }

        RunItem item(Run run) {
            List<Failure> list = failures(run);
            return new RunItem(run, list.isEmpty() ? null : list.getFirst(), isProblem(run), resolvedBy(run));
        }
    }
}
