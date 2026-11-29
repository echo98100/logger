package dev.logger.model;

import java.time.Instant;
import java.util.List;

/**
 * 실행 안의 단계. GitHub Actions 는 job (children = step), Jenkins 는 pipeline stage.
 *
 * @param id       실행 안에서 유일한 값 (GHA job id, Jenkins stage id)
 * @param order    화면에 보여 줄 순서
 * @param children 하위 단계 (GHA step). 없으면 빈 리스트
 */
public record Stage(
        String id,
        String name,
        int order,
        RunResult result,
        Instant startedAt,
        Instant finishedAt,
        List<Stage> children) {

    public Stage {
        children = children == null ? List.of() : List.copyOf(children);
    }
}
