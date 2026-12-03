package dev.logger.model;

import java.util.List;

/**
 * 실패 하나와 그 분석 결과.
 *
 * @param stageId        실패한 단계 (GHA job, Jenkins stage)
 * @param stepName       실패한 하위 단계 이름 (GHA step). 없으면 null
 * @param excerpt        실패 구간만 잘라 낸 로그 (startLine 은 단계 로그 기준)
 * @param signature      오류 구간을 정규화한 값. 같은 원인의 반복 실패를 묶고 LLM 결과를 재사용할 때 쓴다
 * @param analysis       LLM 분석 상태
 * @param analysisNote   분석하지 못한 이유 (실패·건너뜀일 때 화면에 보여 줌). 없으면 null
 * @param classification LLM 분석 결과. 아직 없으면 null
 */
public record Failure(
        String runId,
        String stageId,
        String stepName,
        LogChunk excerpt,
        String signature,
        Analysis analysis,
        String analysisNote,
        Classification classification) {

    public Failure {
        analysis = analysis == null ? Analysis.NONE : analysis;
    }

    /** 분석 결과를 바꾼 사본 */
    public Failure with(Analysis analysis, String note, Classification classification) {
        return new Failure(runId, stageId, stepName, excerpt, signature, analysis, note, classification);
    }

    /** 같은 실패인지 (분석 결과를 붙일 대상 찾기) */
    public boolean sameAs(Failure other) {
        return stageId.equals(other.stageId) && java.util.Objects.equals(signature, other.signature);
    }

    public enum Analysis {
        /** 자동 분석 대상이 아님 (LLM 꺼짐·오래된 실패·하루 상한). 화면에서 버튼으로 요청할 수 있다 */
        NONE,
        /** 분석 대기·진행 중 */
        PENDING,
        DONE,
        /** 호출 실패. analysisNote 에 이유 */
        FAILED
    }

    /**
     * @param category   코드 문제인지 환경 문제인지
     * @param title      무엇이 실패했는지 쉬운 말로 한 줄
     * @param keyLine    로그에서 핵심 오류 줄 (화면에서 강조). 못 찾으면 null
     * @param cause      왜 실패했는지 쉬운 말로
     * @param fix        해결 순서
     * @param confidence 0.0 ~ 1.0
     * @param toCheck    사람이 직접 확인할 것
     */
    public record Classification(
            Category category,
            String title,
            String keyLine,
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
