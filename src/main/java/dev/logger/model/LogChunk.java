package dev.logger.model;

/**
 * 단계 로그의 일부.
 *
 * @param startLine 원본 로그에서 이 조각이 시작하는 줄 번호 (1부터)
 * @param text      마스킹을 거친 본문
 */
public record LogChunk(String runId, String stageId, int startLine, String text) {
}
