package dev.logger.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

import dev.logger.config.LoggerProperties;
import dev.logger.model.Failure;
import dev.logger.model.LogChunk;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Stage;

/**
 * 끝난 실행에서 실패한 단계를 찾아 실패 구간을 자르고 규칙으로 분류한다.
 * <ul>
 *   <li>실패·불안정한 실행: 실패한 단계마다 Failure (규칙이 안 맞으면 분류 없이)</li>
 *   <li>건너뛴 실행(NOT_BUILT 등): 규칙이 맞을 때만 Failure (예: 토큰 만료로 배포 건너뜀)</li>
 * </ul>
 */
@Component
public class FailureAnalyzer {

    private final RuleEngine rules;
    private final int contextLines;
    private final int maxFailures;

    public FailureAnalyzer(RuleEngine rules, LoggerProperties properties) {
        this.rules = rules;
        this.contextLines = properties.analysis().contextLines();
        this.maxFailures = properties.analysis().maxFailuresPerRun();
    }

    /** @param logs 단계 id → 마스킹된 로그 */
    public List<Failure> analyze(Run run, Map<String, String> logs) {
        RunResult result = run.result();
        if (result == RunResult.RUNNING || result == RunResult.SUCCESS || result == RunResult.CANCELLED
                || result == RunResult.SKIPPED) {
            return List.of();
        }
        boolean failed = result.isFailure();
        List<Failure> failures = new ArrayList<>();
        for (Stage stage : candidates(run, logs, failed)) {
            String text = logs.get(stage.id());
            if (text == null) {
                continue;
            }
            List<String> lines = text.lines().toList();
            String step = failedStep(stage);
            String stageName = step == null ? stage.name() : stage.name() + " › " + step;
            Optional<RuleEngine.Match> match = rules.classify(run.source(), stageName, lines);
            if (!failed && match.isEmpty()) {
                continue;
            }
            LogExcerpts.Excerpt excerpt = LogExcerpts.extract(lines,
                    match.map(RuleEngine.Match::line).orElse(null), contextLines);
            failures.add(new Failure(run.id(), stage.id(), step,
                    new LogChunk(run.id(), stage.id(), excerpt.startLine(), excerpt.text()),
                    match.map(RuleEngine.Match::classification).orElse(null)));
            if (failures.size() >= maxFailures) {
                break;
            }
        }
        return failures;
    }

    /** 실패한 단계부터. 실패한 단계가 없으면(예: NOT_BUILT) 로그가 있는 단계 전부. */
    private static List<Stage> candidates(Run run, Map<String, String> logs, boolean failed) {
        List<Stage> bad = run.stages().stream().filter(s -> s.result().isFailure()).toList();
        if (!bad.isEmpty()) {
            return bad;
        }
        List<Stage> withLogs = run.stages().stream().filter(s -> logs.containsKey(s.id())).toList();
        if (!withLogs.isEmpty() || !failed) {
            return withLogs;
        }
        return run.stages();
    }

    private static String failedStep(Stage stage) {
        return stage.children().stream()
                .filter(s -> s.result().isFailure())
                .map(Stage::name)
                .findFirst()
                .orElse(null);
    }
}
