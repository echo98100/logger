package dev.logger.model;

/**
 * 실행·단계의 결과. GitHub Actions 의 status/conclusion 과 Jenkins 의 result 를 이 값으로 맞춘다.
 */
public enum RunResult {
    /** 대기 중이거나 실행 중 */
    RUNNING,
    SUCCESS,
    FAILURE,
    CANCELLED,
    SKIPPED,
    /** Jenkins UNSTABLE (테스트 일부 실패 등) */
    UNSTABLE,
    /** Jenkins NOT_BUILT (조건이 안 맞아 건너뜀) */
    NOT_BUILT,
    UNKNOWN;

    public boolean isFailure() {
        return this == FAILURE || this == UNSTABLE;
    }
}
