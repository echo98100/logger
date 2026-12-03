package dev.logger.store;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import dev.logger.model.Failure;
import dev.logger.model.Run;

/**
 * 수집한 실행·로그·실패 분석을 두는 곳. 지금은 메모리({@link InMemoryRunStore})만 있다.
 * 나중에 DB 로 바꿀 때 이 인터페이스만 새로 구현한다.
 */
public interface RunStore {

    /** 같은 id 가 있으면 덮어쓴다 (실행 중 → 완료 갱신). */
    void saveRun(Run run);

    Optional<Run> findRun(String runId);

    /** 조건에 맞는 실행. 시작 시각이 최근인 순서. */
    List<Run> listRuns(RunQuery query);

    /** 저장된 실행 전체. 시작 시각이 최근인 순서. */
    List<Run> allRuns();

    long countRuns();

    /** 단계 로그 전체를 저장한다. 크기 한도를 넘으면 뒤쪽을 남긴다. */
    void saveLog(String runId, String stageId, String text);

    Optional<String> findLog(String runId, String stageId);

    /** 실행의 실패 분석을 통째로 바꾼다. */
    void saveFailures(String runId, List<Failure> failures);

    /** 없으면 빈 리스트. */
    List<Failure> findFailures(String runId);

    /** 실패 분석을 읽고 바꾸는 일을 한 번에 한다 (수집과 LLM 분석이 동시에 고칠 때 덮어쓰지 않게). */
    void updateFailures(String runId, UnaryOperator<List<Failure>> update);
}
