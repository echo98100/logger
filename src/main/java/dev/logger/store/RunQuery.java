package dev.logger.store;

import dev.logger.model.RunResult;
import dev.logger.model.Source;

/**
 * 실행 목록 조건. null 인 조건은 적용하지 않는다.
 *
 * @param commitSha 앞부분만 줘도 된다 (7자리 등)
 */
public record RunQuery(Source source, RunResult result, String commitSha, int limit) {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 500;

    public RunQuery {
        if (limit <= 0) {
            limit = DEFAULT_LIMIT;
        }
        limit = Math.min(limit, MAX_LIMIT);
    }

    public static RunQuery all() {
        return new RunQuery(null, null, null, DEFAULT_LIMIT);
    }
}
