package dev.logger.api;

import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import dev.logger.insight.RunInsights;
import dev.logger.insight.Views.RunDetail;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Source;
import dev.logger.store.RunQuery;
import dev.logger.store.RunStore;

@RestController
@RequestMapping("/api/runs")
public class RunController {

    private final RunStore store;
    private final RunInsights insights;

    public RunController(RunStore store, RunInsights insights) {
        this.store = store;
        this.insights = insights;
    }

    /** 예: {@code /api/runs?source=jenkins&result=FAILURE&sha=abc1234&limit=20} */
    @GetMapping
    public List<Run> list(
            @RequestParam(required = false) Source source,
            @RequestParam(required = false) RunResult result,
            @RequestParam(required = false) String sha,
            @RequestParam(defaultValue = "" + RunQuery.DEFAULT_LIMIT) int limit) {
        return store.listRuns(new RunQuery(source, result, sha, limit));
    }

    /** 실행 + 실패 분석 + 이후 상태 + 반복 여부 + 커밋 흐름. */
    @GetMapping("/{runId}")
    public ResponseEntity<RunDetail> get(@PathVariable String runId) {
        return ResponseEntity.of(insights.detail(runId));
    }

    @GetMapping(value = "/{runId}/stages/{stageId}/log", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> log(@PathVariable String runId, @PathVariable String stageId) {
        return ResponseEntity.of(store.findLog(runId, stageId));
    }
}
