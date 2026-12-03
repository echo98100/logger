package dev.logger.demo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import dev.logger.analysis.LogExcerpts;
import dev.logger.model.Failure;
import dev.logger.model.Failure.Category;
import dev.logger.model.Failure.Classification;
import dev.logger.model.Failure.FixStep;
import dev.logger.model.LogChunk;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Source;
import dev.logger.model.Stage;
import dev.logger.store.RunStore;

/**
 * {@code demo} 프로필에서 화면 확인용 가짜 데이터를 넣는다.
 * 시각은 모두 "지금" 기준 상대값이라 언제 띄워도 최근 데이터처럼 보인다.
 * <p>
 * 시나리오 (가상의 {@code acme/shop} 모노레포 + Jenkins 배포 잡):
 * <ul>
 *   <li>PR 검사: 테스트 실패(코드), 포맷 실패 → 이후 성공(해결됨), 분석 결과가 없는 실패</li>
 *   <li>빌드: develop 에서 수동 실행해 OIDC 거부(설정) → 이후 성공, 지금 실행 중인 빌드</li>
 *   <li>배포: 토큰 만료로 3번 건너뜀(인프라) → 성공, 마이그레이션 때문에 기동 실패·롤백이 2번 반복(코드)</li>
 * </ul>
 */
@Component
@Profile("demo")
public class DemoDataLoader {

    private static final Logger log = LoggerFactory.getLogger(DemoDataLoader.class);

    private static final String REPO = "acme/shop";
    private static final String DEPLOY_JOB = "shop-deploy";
    private static final DateTimeFormatter GHA_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSS'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter JENKINS_TIME =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private final RunStore store;
    private final Clock clock;
    private Instant now;

    public DemoDataLoader(RunStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void load() {
        now = clock.instant();
        String shaA = sha("주문 취소 API 추가");
        String shaB = sha("V7 마이그레이션 컬럼 이름 수정");
        String shaC = sha("환불 상태 표시");
        String shaD = sha("주문 목록 페이지네이션");

        // ── PR 검사: Backend CI ─────────────────────────────────────
        ciSuccess("Backend CI", 210, "kim-dev", "feature/order-cancel", "주문 취소 API 추가", ago(3, 40), 95, backendSteps(false));
        ciSuccess("Backend CI", 211, "lee-dev", "fix/migration-column", "V7 마이그레이션 컬럼 이름 수정", ago(2, 5), 101, backendSteps(false));
        Run be212 = gha("Backend CI", PipelineKind.CHECK, 212, RunResult.FAILURE, sha("환불 API 추가"), "pull_request",
                "park-dev", "feature/refund-api", "환불 API 추가", ago(0, 18), 86,
                List.of(job("build", "build", RunResult.FAILURE, 0, 86, backendSteps(true))));
        save(be212, "backend-ci-test-failure.log", Map.of());
        failure(be212, "build", "Build with Gradle", "##[error]", 24, 0, ai(Category.CODE,
                "주문 취소 테스트에서 재고 값이 기대와 달라요",
                "OrderServiceTest > 주문_취소_시_재고를_복구한다() FAILED",
                "테스트 42개 중 1개가 실패했어요. 주문을 취소하면 재고가 10으로 돌아와야 하는데 9가 나왔어요 "
                        + "(OrderServiceTest.java 88번째 줄). 이번 변경이 재고 복구 로직에 영향을 줬을 가능성이 커요.",
                List.of(
                        new FixStep("실패한 테스트만 내 컴퓨터에서 실행해서 같은 실패가 나는지 확인해요.",
                                "cd backend && ./gradlew test --tests 'com.acme.shop.order.OrderServiceTest'"),
                        new FixStep("주문 취소 시 재고를 되돌리는 코드(OrderService 의 취소 처리)를 확인해서 고쳐요.", null),
                        new FixStep("고친 뒤 같은 브랜치에 push 하면 PR 검사가 다시 돌아요.", null)),
                List.of("코드가 틀린 건지, 요구사항이 바뀌어서 테스트 기대값을 고쳐야 하는 건지 판단이 필요해요.")));

        // ── PR 검사: AI CI (포맷 실패 → 다음 커밋에서 해결) ──────────────────
        Run ai76 = gha("AI CI", PipelineKind.CHECK, 76, RunResult.SUCCESS, sha("ai76"), "pull_request", "sora-dev",
                "feature/agent-tools", "에이전트 도구 목록 정리", ago(5, 0), 64, aiJobs(RunResult.SUCCESS, 64));
        save(ai76, "ai-ci-ok.log", Map.of());
        Run ai77 = gha("AI CI", PipelineKind.CHECK, 77, RunResult.FAILURE, sha("ai77"), "pull_request", "sora-dev",
                "feature/anomaly-threshold", "이상 탐지 임계값 설정 분리", ago(0, 52), 41, aiJobs(RunResult.FAILURE, 41));
        save(ai77, "ai-ci-ruff.log", Map.of());
        failure(ai77, "lint-model", "Ruff format check", "##[error]", 3, 0, ai(Category.CODE,
                "코드 모양(포맷)이 규칙과 달라요: 파일 2개",
                "Would reformat: app/routers/anomaly.py",
                "ruff(파이썬 코드 모양 검사 도구)가 들여쓰기·줄바꿈이 규칙과 다른 파일 2개를 찾았어요 "
                        + "(app/routers/anomaly.py, app/services/detector.py). 코드 동작 문제는 아니고 모양만 맞추면 돼요.",
                List.of(
                        new FixStep("포맷을 자동으로 맞춰요.", "cd ai-model && ruff format ."),
                        new FixStep("바뀐 파일을 커밋해서 push 해요.", "git commit -am 'style: ruff format' && git push"),
                        new FixStep("다음부터는 커밋 전에 한 번 돌려 보세요.", "ruff format --check . && ruff check .")),
                List.of()));
        Run ai78 = gha("AI CI", PipelineKind.CHECK, 78, RunResult.SUCCESS, sha("ai78"), "pull_request", "sora-dev",
                "feature/anomaly-threshold", "style: ruff format", ago(0, 37), 66, aiJobs(RunResult.SUCCESS, 66));
        save(ai78, "ai-ci-ok.log", Map.of());

        // ── PR 검사: Frontend CI (분석 결과 없음: LLM 이 꺼져 있을 때의 모습) ────────────────────────
        ciSuccess("Frontend CI", 153, "kim-dev", "feature/order-list", "주문 목록 페이지네이션", ago(2, 50), 48, frontendSteps(false));
        Run fe154 = gha("Frontend CI", PipelineKind.CHECK, 154, RunResult.FAILURE, sha("환불 요청 화면"), "pull_request",
                "kim-dev", "feature/refund-ui", "환불 요청 화면", ago(0, 9), 39,
                List.of(job("build", "build", RunResult.FAILURE, 0, 39, frontendSteps(true))));
        save(fe154, "frontend-ci-unknown.log", Map.of());
        failure(fe154, "build", "Build", "##[error]", 5, 0, null);

        // ── 빌드: Build & Release ──────────────────────────────────────
        Run rel87 = gha("Build & Release", PipelineKind.BUILD, 87, RunResult.FAILURE, shaD, "workflow_dispatch",
                "lee-dev", "develop", "주문 목록 페이지네이션", ago(6, 0), 38, releaseJobs(RunResult.FAILURE, 38));
        save(rel87, "release-oidc.log", Map.of());
        failure(rel87, "build-backend", "Configure AWS credentials", "##[error]", 9, 0, ai(Category.CONFIG,
                "AWS 권한을 못 받았어요: main 이 아닌 브랜치에서 실행했어요",
                "##[error]Could not assume role with OIDC: Not authorized to perform sts:AssumeRoleWithWebIdentity",
                "GitHub 가 AWS 에 \"나 이 저장소야\" 하고 임시 권한을 받는 단계(OIDC)에서 거절당했어요. "
                        + "이 실행은 develop 브랜치에서 수동으로 돌렸는데, AWS 쪽은 main 브랜치만 허용하게 돼 있어요. 코드 문제는 아니에요.",
                List.of(
                        new FixStep("main 브랜치에서 다시 실행해요.", "gh workflow run deploy.yml --ref main"),
                        new FixStep("워크플로에 environment 를 지정했다면 빼 주세요. 지정하면 AWS 가 보는 실행 정보가 바뀌어서 거절돼요.", null)),
                List.of("main 에서 실행했는데도 실패하면, AWS 역할의 신뢰 조건을 관리자에게 확인해 달라고 하세요.")));

        Run rel88 = gha("Build & Release", PipelineKind.BUILD, 88, RunResult.SUCCESS, shaA, "push", "kim-dev", "main",
                "주문 취소 API 추가", ago(3, 12), 142, releaseJobs(RunResult.SUCCESS, 142));
        save(rel88, "release-ok.log", Map.of("{SHA}", shaA, "{SHA7}", shaA.substring(0, 7)));
        Run rel89 = gha("Build & Release", PipelineKind.BUILD, 89, RunResult.SUCCESS, shaB, "push", "lee-dev", "main",
                "V7 마이그레이션 컬럼 이름 수정", ago(1, 38), 151, releaseJobs(RunResult.SUCCESS, 151));
        save(rel89, "release-ok.log", Map.of("{SHA}", shaB, "{SHA7}", shaB.substring(0, 7)));
        Run rel90 = gha("Build & Release", PipelineKind.BUILD, 90, RunResult.RUNNING, shaC, "push", "kim-dev", "main",
                "환불 상태 표시", ago(0, 3), 0, releaseJobs(RunResult.RUNNING, 180));
        save(rel90, "release-running.log", Map.of());

        // ── 배포: Jenkins shop-deploy ─────────────────────────────────
        for (int[] spec : new int[][] {{138, 290}, {139, 260}, {140, 230}}) {
            Run skipped = jenkins(spec[0], RunResult.NOT_BUILT, sha("manifests-old"), null, "timer", null,
                    "토큰 만료 → 건너뜀", Duration.ofMinutes(spec[1]), 4, deployStages(RunResult.NOT_BUILT, 4));
            save(skipped, "deploy-token-expired.log", Map.of());
            failure(skipped, "s-access", null, "error: You must", 2, 2, ai(Category.INFRA,
                    "클러스터 접속 토큰이 만료돼서 배포를 건너뛰었어요",
                    "error: You must be logged in to the server (the server has asked for the client to provide credentials)",
                    "Jenkins 가 쿠버네티스 클러스터에 접속할 때 쓰는 토큰(kubeconfig)이 만료됐어요. "
                            + "코드 문제는 아니지만, 토큰을 새로 넣기 전까지는 어떤 변경도 배포되지 않아요.",
                    List.of(
                            new FixStep("Jenkins 가 도는 PC 에서 토큰을 새로 발급받아 kubeconfig 에 넣어요.", null),
                            new FixStep("접속되는지 확인해요. yes 가 나와야 해요.",
                                    "kubectl --context shop -n shop auth can-i patch deployments"),
                            new FixStep("Jenkins 에서 잡을 한 번 수동으로 실행하거나, 다음 정기 실행을 기다려요.", null)),
                    List.of("토큰 값은 채팅·Git·스크린샷에 올리지 마세요.")));
        }

        Run dep141 = jenkins(141, RunResult.SUCCESS, sha("manifests-A"), shaA, "scm", "github-actions[bot]",
                "변경 있음 → 배포", Duration.ofMinutes(186), 74, deployStages(RunResult.SUCCESS, 74));
        save(dep141, "deploy-ok.log", Map.of("{SHA}", shaA, "{SHA7}", shaA.substring(0, 7)));

        Map<String, String> crash = Map.of("{SHA}", shaB, "{SHA7}", shaB.substring(0, 7), "{PREV}", shaA);
        Classification flyway = ai(Category.CODE,
                "새 backend 가 뜨지 못했어요: 이미 적용된 DB 마이그레이션 V7 을 수정했어요",
                "Migration checksum mismatch for migration version 7",
                "새 backend 가 시작하다가 멈춰서(CrashLoopBackOff) 직전 버전으로 되돌렸어요. "
                        + "이미 DB 에 적용된 V7 마이그레이션 파일 내용이 바뀌어서, Flyway(DB 변경 이력 관리 도구)가 "
                        + "기록과 파일이 다르다(checksum 불일치)며 시작을 막았어요. 고치기 전까지 정기 실행 때마다 같은 실패가 반복돼요.",
                List.of(
                        new FixStep("수정한 V7 파일을 원래 내용으로 되돌리고, 바꾸려던 내용은 새 마이그레이션 파일(V10 등)로 추가해요.",
                                "git log -p -- 'backend/src/main/resources/db/migration/V7__*'"),
                        new FixStep("내 컴퓨터에서도 같은 오류가 나면 로컬 DB 를 초기화해요.", "docker compose down -v"),
                        new FixStep("고친 버전이 배포되기 전까지 반복 실패를 멈추려면, 매니페스트 저장소의 배포 커밋을 되돌려요.",
                                "git revert 8c2d4f1")),
                List.of("운영 DB 에 flyway repair 를 직접 실행하지 마세요. 팀과 먼저 상의하세요."));
        Run dep142 = jenkins(142, RunResult.FAILURE, sha("manifests-B"), shaB, "scm", "github-actions[bot]",
                "변경 있음 → 배포 · 기동 실패, 롤백함", Duration.ofMinutes(92), 331, deployStages(RunResult.FAILURE, 331));
        save(dep142, "deploy-crash.log", crash);
        failure(dep142, "s-rollout", null, "기동 실패", 17, 3, flyway);
        Run dep143 = jenkins(143, RunResult.FAILURE, sha("manifests-B"), shaB, "timer", null,
                "변경 있음 → 배포 · 기동 실패, 롤백함", Duration.ofMinutes(62), 328, deployStages(RunResult.FAILURE, 328));
        save(dep143, "deploy-crash.log", crash);
        failure(dep143, "s-rollout", null, "기동 실패", 17, 3, flyway);

        log.info("데모 데이터: 실행 {}개를 넣었습니다", store.countRuns());
    }

    // ── 실행 만들기 ────────────────────────────────────────────────

    private void ciSuccess(String workflow, long number, String actor, String branch, String title, Duration ago,
            int seconds, List<StageSpec> steps) {
        Run run = gha(workflow, PipelineKind.CHECK, number, RunResult.SUCCESS, sha(workflow + number), "pull_request",
                actor, branch, title, ago, seconds,
                List.of(job("build", "build", RunResult.SUCCESS, 0, seconds, steps)));
        store.saveRun(run);
    }

    private Run gha(String workflow, PipelineKind kind, long number, RunResult result, String commitSha, String event,
            String actor, String branch, String title, Duration ago, int seconds, List<StageSpec> jobs) {
        Instant started = now.minus(ago);
        String externalId = String.valueOf(19_400_000_000L + Math.abs(workflow.hashCode() % 1000) * 1000L + number);
        return new Run(
                Run.idOf(Source.GITHUB_ACTIONS, REPO, workflow, externalId),
                Source.GITHUB_ACTIONS, REPO, workflow, kind, externalId, number, result,
                commitSha, commitSha, branch, event, actor, title,
                started, result == RunResult.RUNNING ? null : started.plusSeconds(seconds),
                "https://example.com/" + REPO + "/actions/runs/" + externalId,
                toStages(jobs, started));
    }

    private Run jenkins(long number, RunResult result, String manifestSha, String traceSha, String event, String actor,
            String description, Duration ago, int seconds, List<StageSpec> stages) {
        Instant started = now.minus(ago);
        String externalId = String.valueOf(number);
        return new Run(
                Run.idOf(Source.JENKINS, null, DEPLOY_JOB, externalId),
                Source.JENKINS, null, DEPLOY_JOB, PipelineKind.DEPLOY, externalId, number, result,
                manifestSha, traceSha, "main", event, actor, description,
                started, started.plusSeconds(seconds),
                "http://localhost:8080/job/" + DEPLOY_JOB + "/" + number + "/",
                toStages(stages, started));
    }

    private void save(Run run, String logResource, Map<String, String> placeholders) {
        store.saveRun(run);
        Duration span = run.finishedAt() != null
                ? Duration.between(run.startedAt(), run.finishedAt())
                : Duration.between(run.startedAt(), now);
        readStageLogs(logResource, placeholders, run.source(), run.startedAt(), span)
                .forEach((stageId, text) -> store.saveLog(run.id(), stageId, text));
    }

    /** 저장된 단계 로그에서 anchor 가 처음 나오는 줄 기준으로 앞 before 줄, 뒤 after 줄을 잘라 실패를 저장한다. */
    private void failure(Run run, String stageId, String stepName, String anchor, int before, int after,
            Classification classification) {
        String text = store.findLog(run.id(), stageId).orElseThrow();
        List<String> lines = Arrays.asList(text.split("\n", -1));
        int index = 0;
        while (index < lines.size() && !lines.get(index).contains(anchor)) {
            index++;
        }
        int from = Math.max(0, index - before);
        int to = Math.min(lines.size(), index + after + 1);
        LogChunk excerpt = new LogChunk(run.id(), stageId, from + 1, String.join("\n", lines.subList(from, to)));
        List<Failure> list = new ArrayList<>(store.findFailures(run.id()));
        list.add(new Failure(run.id(), stageId, stepName, excerpt, LogExcerpts.signature(excerpt.text()),
                classification == null ? Failure.Analysis.NONE : Failure.Analysis.DONE, null, classification));
        store.saveFailures(run.id(), list);
    }

    /** LLM 이 분석했을 때 나올 모양의 결과 */
    private static Classification ai(Category category, String title, String keyLine, String cause,
            List<FixStep> fix, List<String> toCheck) {
        return new Classification(category, title, keyLine, cause, fix, 0.9, toCheck);
    }

    // ── 단계 구성 ────────────────────────────────────────────────

    /** 실행 시작 기준 상대 시각(초)으로 적는 단계. */
    private record StageSpec(String id, String name, RunResult result, int start, int seconds, List<StageSpec> children) {
    }

    private static StageSpec job(String id, String name, RunResult result, int start, int seconds, List<StageSpec> steps) {
        return new StageSpec(id, name, result, start, seconds, steps);
    }

    private static StageSpec step(String id, String name, RunResult result, int start, int seconds) {
        return new StageSpec(id, name, result, start, seconds, List.of());
    }

    private static List<StageSpec> backendSteps(boolean testFails) {
        RunResult build = testFails ? RunResult.FAILURE : RunResult.SUCCESS;
        return List.of(
                step("1", "Set up job", RunResult.SUCCESS, 0, 2),
                step("2", "Checkout", RunResult.SUCCESS, 2, 3),
                step("3", "Set up JDK 21", RunResult.SUCCESS, 5, 8),
                step("4", "Build with Gradle", build, 13, 72),
                step("5", "Docker build", testFails ? RunResult.SKIPPED : RunResult.SUCCESS, 85, testFails ? 0 : 6),
                step("6", "Post Set up JDK 21", RunResult.SUCCESS, 85, 1),
                step("7", "Complete job", RunResult.SUCCESS, 86, 0));
    }

    private static List<StageSpec> frontendSteps(boolean buildFails) {
        RunResult build = buildFails ? RunResult.FAILURE : RunResult.SUCCESS;
        return List.of(
                step("1", "Set up job", RunResult.SUCCESS, 0, 2),
                step("2", "Checkout", RunResult.SUCCESS, 2, 2),
                step("3", "Set up Node", RunResult.SUCCESS, 4, 3),
                step("4", "Install", RunResult.SUCCESS, 7, 11),
                step("5", "Lint", RunResult.SUCCESS, 18, 9),
                step("6", "Build", build, 27, 11),
                step("7", "Docker build", buildFails ? RunResult.SKIPPED : RunResult.SUCCESS, 38, buildFails ? 0 : 8),
                step("8", "Complete job", RunResult.SUCCESS, 38, 1));
    }

    private static List<StageSpec> aiJobs(RunResult model, int seconds) {
        boolean fails = model == RunResult.FAILURE;
        return List.of(
                job("lint-model", "lint-test (ai-model)", model, 0, seconds, List.of(
                        step("1", "Set up job", RunResult.SUCCESS, 0, 2),
                        step("2", "Checkout", RunResult.SUCCESS, 2, 2),
                        step("3", "Set up Python", RunResult.SUCCESS, 4, 6),
                        step("4", "Install", RunResult.SUCCESS, 10, 18),
                        step("5", "Ruff check", RunResult.SUCCESS, 28, 2),
                        step("6", "Ruff format check", model, 30, 2),
                        step("7", "Pytest", fails ? RunResult.SKIPPED : RunResult.SUCCESS, 32, fails ? 0 : 20),
                        step("8", "Docker build", fails ? RunResult.SKIPPED : RunResult.SUCCESS, 32, fails ? 0 : 9))),
                job("lint-agent", "lint-test (ai-agent)", RunResult.SUCCESS, 0, Math.min(seconds, 52), List.of(
                        step("1", "Ruff check", RunResult.SUCCESS, 20, 2),
                        step("2", "Ruff format check", RunResult.SUCCESS, 22, 2),
                        step("3", "Pytest", RunResult.SUCCESS, 24, 18))));
    }

    private static List<StageSpec> releaseJobs(RunResult result, int seconds) {
        boolean running = result == RunResult.RUNNING;
        boolean failed = result == RunResult.FAILURE;
        RunResult build = running ? RunResult.RUNNING : result;
        RunResult release = running ? RunResult.RUNNING : failed ? RunResult.SKIPPED : RunResult.SUCCESS;
        return List.of(
                job("changes", "changes", RunResult.SUCCESS, 0, 6, List.of()),
                job("build-backend", "build (backend)", build, 8, seconds - 20, List.of(
                        step("1", "Set up job", RunResult.SUCCESS, 8, 1),
                        step("2", "Checkout", RunResult.SUCCESS, 9, 2),
                        step("3", "Configure AWS credentials", failed ? RunResult.FAILURE : RunResult.SUCCESS, 11, 9),
                        step("4", "Login to ECR", failed ? RunResult.SKIPPED : RunResult.SUCCESS, 20, failed ? 0 : 2),
                        step("5", "Build and push", failed ? RunResult.SKIPPED : build, 22, failed ? 0 : seconds - 40))),
                job("release", "release", release, seconds - 12, failed ? 0 : 12, List.of()));
    }

    private static List<StageSpec> deployStages(RunResult result, int seconds) {
        if (result == RunResult.NOT_BUILT) {
            return List.of(
                    job("s-access", "클러스터 접속 확인", RunResult.NOT_BUILT, 0, seconds, List.of()),
                    job("s-diff", "변경 내용", RunResult.SKIPPED, seconds, 0, List.of()),
                    job("s-dry", "사전 검증", RunResult.SKIPPED, seconds, 0, List.of()),
                    job("s-apply", "배포", RunResult.SKIPPED, seconds, 0, List.of()),
                    job("s-rollout", "기동 확인", RunResult.SKIPPED, seconds, 0, List.of()));
        }
        return List.of(
                job("s-access", "클러스터 접속 확인", RunResult.SUCCESS, 0, 3, List.of()),
                job("s-diff", "변경 내용", RunResult.SUCCESS, 3, 5, List.of()),
                job("s-dry", "사전 검증", RunResult.SUCCESS, 8, 4, List.of()),
                job("s-apply", "배포", RunResult.SUCCESS, 12, 3, List.of()),
                job("s-rollout", "기동 확인", result, 15, seconds - 15, List.of()));
    }

    private static List<Stage> toStages(List<StageSpec> specs, Instant runStart) {
        List<Stage> stages = new ArrayList<>();
        for (int i = 0; i < specs.size(); i++) {
            StageSpec spec = specs.get(i);
            Instant start = runStart.plusSeconds(spec.start());
            Instant end = spec.result() == RunResult.RUNNING ? null : start.plusSeconds(spec.seconds());
            stages.add(new Stage(spec.id(), spec.name(), i, spec.result(),
                    spec.result() == RunResult.SKIPPED ? null : start,
                    spec.result() == RunResult.SKIPPED ? null : end,
                    toStages(spec.children(), runStart)));
        }
        return stages;
    }

    // ── 로그 파일 ────────────────────────────────────────────────

    /** "=== 단계id" 로 나뉜 로그 파일을 읽어 줄마다 출처 형식의 타임스탬프를 붙인다. */
    private static Map<String, String> readStageLogs(String resource, Map<String, String> placeholders, Source source,
            Instant start, Duration span) {
        String raw;
        try {
            raw = new ClassPathResource("demo/" + resource).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            raw = raw.replace(entry.getKey(), entry.getValue());
        }
        List<String> lines = raw.lines().toList();
        long total = lines.size();
        Map<String, StringBuilder> stages = new LinkedHashMap<>();
        StringBuilder current = null;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("=== ")) {
                current = stages.computeIfAbsent(line.substring(4).trim(), k -> new StringBuilder());
                continue;
            }
            if (current == null) {
                continue;
            }
            Instant at = start.plusMillis(span.toMillis() * i / Math.max(1, total));
            String stamp = source == Source.GITHUB_ACTIONS ? GHA_TIME.format(at) : JENKINS_TIME.format(at);
            current.append(stamp).append(' ').append(line).append('\n');
        }
        Map<String, String> result = new LinkedHashMap<>();
        stages.forEach((id, text) -> result.put(id, text.toString()));
        return result;
    }

    // ── 기타 ────────────────────────────────────────────────────

    private static Duration ago(int hours, int minutes) {
        return Duration.ofHours(hours).plusMinutes(minutes);
    }

    /** 데모용 가짜 커밋 sha (같은 입력이면 같은 값). */
    private static String sha(String seed) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(("demo:" + seed).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
