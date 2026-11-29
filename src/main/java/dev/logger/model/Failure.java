package dev.logger.model;

import java.util.List;

/**
 * 실패 하나와 그 분석 결과.
 *
 * @param stageId        실패한 단계 (GHA job, Jenkins stage)
 * @param stepName       실패한 하위 단계 이름 (GHA step). 없으면 null
 * @param excerpt        실패 구간만 잘라 낸 로그 (startLine 은 단계 로그 기준)
 * @param classification 분석 결과. 알려진 패턴이 아니면 null
 */
public record Failure(String runId, String stageId, String stepName, LogChunk excerpt, Classification classification) {

    /**
     * @param by         누가 분류했는지 (규칙 또는 LLM)
     * @param ruleId     규칙으로 분류했으면 규칙 id. 같은 원인이 반복되는지 셀 때도 쓴다
     * @param category   코드 문제인지 환경 문제인지
     * @param title      한 줄 요약
     * @param fix        해결 순서
     * @param confidence 0.0 ~ 1.0 (규칙은 1.0)
     * @param toCheck    사람이 직접 확인할 것
     */
    public record Classification(
            ClassifiedBy by,
            String ruleId,
            Category category,
            String title,
            String cause,
            List<FixStep> fix,
            double confidence,
            List<String> toCheck) {

        public Classification {
            fix = fix == null ? List.of() : List.copyOf(fix);
            toCheck = toCheck == null ? List.of() : List.copyOf(toCheck);
        }
    }

    /** @param command 복사해서 쓸 명령. 없으면 null */
    public record FixStep(String text, String command) {
    }

    public enum ClassifiedBy { RULE, LLM }

    public enum Category {
        /** 코드·테스트·포맷 문제 → 코드를 고쳐야 함 */
        CODE,
        /** 워크플로·매니페스트·환경변수 설정 문제 */
        CONFIG,
        /** 토큰·네트워크·권한·클러스터 등 환경 문제 → 코드 문제가 아님 */
        INFRA,
        UNKNOWN
    }
}
