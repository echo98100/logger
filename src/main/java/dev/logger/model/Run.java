package dev.logger.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

/**
 * 출처와 상관없는 실행 하나.
 *
 * @param id         logger 안에서 쓰는 id ({@link #idOf} 로 만듦, URL 에 그대로 쓸 수 있음)
 * @param repository GHA: {@code owner/repo}. Jenkins: null
 * @param pipeline   GHA: 워크플로 이름, Jenkins: 잡 이름
 * @param kind       흐름에서의 역할 (검사·빌드·배포)
 * @param externalId 출처의 id (GHA run_id, Jenkins 빌드 번호). 출처 API 를 다시 부를 때 쓴다
 * @param number     화면에 보여 줄 번호 (GHA run_number, Jenkins 빌드 번호)
 * @param commitSha  이 실행이 대상으로 한 커밋 (Jenkins CD 면 매니페스트 저장소 커밋)
 * @param traceSha   CI → CD 흐름을 잇는 앱 커밋. GHA 는 commitSha 와 같고,
 *                   배포 실행은 배포 커밋 메시지에서 뽑는다. 모르면 null
 * @param event      실행 계기: pull_request, push, workflow_dispatch, schedule, scm, timer, manual
 * @param actor      실행시킨 사람 (GHA actor, Jenkins 변경 작성자)
 * @param title      GHA: PR 제목이나 커밋 메시지 첫 줄, Jenkins: currentBuild.description
 * @param url        원본 화면 주소
 */
public record Run(
        String id,
        Source source,
        String repository,
        String pipeline,
        PipelineKind kind,
        String externalId,
        long number,
        RunResult result,
        String commitSha,
        String traceSha,
        String branch,
        String event,
        String actor,
        String title,
        Instant startedAt,
        Instant finishedAt,
        String url,
        List<Stage> stages) {

    public Run {
        stages = stages == null ? List.of() : List.copyOf(stages);
        kind = kind == null ? PipelineKind.OTHER : kind;
    }

    /** 출처·저장소·파이프라인·출처 id 로 고정 길이 id 를 만든다. 같은 실행은 항상 같은 id. */
    public static String idOf(Source source, String repository, String pipeline, String externalId) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String key = String.join("\n", source.id(), String.valueOf(repository), pipeline, externalId);
            byte[] hash = digest.digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 같은 파이프라인인지 판단하는 키. */
    public String pipelineKey() {
        return source.id() + "|" + repository + "|" + pipeline;
    }
}
