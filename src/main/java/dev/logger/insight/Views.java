package dev.logger.insight;

import java.time.Instant;
import java.util.List;

import dev.logger.model.Failure;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.Source;

/** 화면에 내려주는 모양. */
public final class Views {

    private Views() {
    }

    /**
     * 실행 + 대표 실패 하나.
     *
     * @param failure    첫 번째 실패 (없으면 null)
     * @param problem    실패로 볼지 (결과가 실패이거나, 실패 분석이 있음. 예: 토큰 만료로 배포를 건너뜀)
     * @param resolvedBy 같은 파이프라인에서 이후 처음 성공한 실행 (없으면 null)
     */
    public record RunItem(Run run, Failure failure, boolean problem, Run resolvedBy) {
    }

    /**
     * @param consecutiveProblems 최근 실행부터 연속으로 실패한 횟수 (0 이면 정상)
     * @param problemSince        연속 실패가 시작된 시각
     */
    public record PipelineStatus(
            Source source,
            String repository,
            String pipeline,
            PipelineKind kind,
            RunItem latest,
            int consecutiveProblems,
            Instant problemSince) {
    }

    /** @param windowHours 통계를 센 기간 */
    public record Stats(int windowHours, int runs, int problems, int failingPipelines) {
    }

    public record Overview(Stats stats, List<RunItem> recentProblems, List<PipelineStatus> pipelines) {
    }

    /**
     * @param latestOfPipeline 같은 파이프라인의 가장 최근 실행 (이 실행이 최신이면 null)
     * @param recurrences      같은 원인(오류 구간이 같음)으로 실패한 다른 실행
     * @param trace            같은 앱 커밋으로 이어진 실행 (시간순)
     */
    public record RunDetail(
            Run run,
            List<Failure> failures,
            boolean problem,
            Run resolvedBy,
            Run latestOfPipeline,
            List<RunItem> recurrences,
            List<RunItem> trace) {
    }

    /** @param sha 찾은 전체 sha */
    public record CommitTrace(String sha, List<RunItem> runs) {
    }
}
