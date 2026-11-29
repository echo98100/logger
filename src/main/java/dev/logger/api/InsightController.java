package dev.logger.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import dev.logger.insight.RunInsights;
import dev.logger.insight.Views.CommitTrace;
import dev.logger.insight.Views.Overview;

@RestController
public class InsightController {

    private final RunInsights insights;

    public InsightController(RunInsights insights) {
        this.insights = insights;
    }

    /** 첫 화면: 최근 실패, 파이프라인 상태, 24시간 통계. */
    @GetMapping("/api/overview")
    public Overview overview() {
        return insights.overview();
    }

    /** 커밋 하나가 빌드 → 배포 흐름에서 어디까지 갔는지. sha 앞부분만 줘도 된다. */
    @GetMapping("/api/commits/{sha}")
    public ResponseEntity<CommitTrace> commit(@PathVariable String sha) {
        if (!sha.matches("[0-9a-fA-F]{4,40}")) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.of(insights.commit(sha));
    }
}
