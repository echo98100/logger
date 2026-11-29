package dev.logger.model;

/** 파이프라인이 CI → CD 흐름에서 맡는 역할. 커밋 화면에서 "어디까지 갔는지" 판단할 때 쓴다. */
public enum PipelineKind {
    /** PR 검사 (빌드·테스트·린트) */
    CHECK,
    /** 이미지 빌드·push, 배포 태그 커밋 */
    BUILD,
    /** 클러스터 반영 */
    DEPLOY,
    OTHER
}
