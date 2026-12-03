package dev.logger.collect.jenkins;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

import dev.logger.ingest.TraceResolver;
import dev.logger.model.PipelineKind;
import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.model.Source;
import dev.logger.model.Stage;

/**
 * Jenkins API 응답(빌드·wfapi·콘솔) → 공통 모델. pull 수집과 push 수신이 같이 쓴다.
 */
public final class JenkinsMapper {

    static final String CONSOLE_STAGE = "console";
    private static final Pattern STAGE_START = Pattern.compile("\\[Pipeline] \\{ \\((.+)\\)\\s*$");
    private static final Pattern JOB_IN_URL = Pattern.compile("/job/(.+?)/\\d+/?$");
    /** Declarative 가 건너뛴 단계 ("skipped due to earlier failure(s)", "… due to when conditional") */
    private static final Pattern STAGE_SKIPPED = Pattern.compile("Stage \"(.+?)\" skipped due to");

    private JenkinsMapper() {
    }

    /** 결과 = 실행 + 단계 id → 로그 */
    public record Mapped(Run run, Map<String, String> logs) {
    }

    /**
     * @param build          빌드 api/json
     * @param stagesJson     wfapi/describe (없으면 null → 콘솔 전체를 단계 하나로)
     * @param console        consoleText (없으면 null)
     * @param resultOverride push 는 빌드가 끝나기 전에 보내므로 currentBuild.currentResult 를 따로 받는다
     */
    public static Mapped map(String job, PipelineKind kind, JsonNode build, JsonNode stagesJson, String console,
            String resultOverride, TraceResolver traces) {
        long number = build.path("number").asLong();
        String externalId = String.valueOf(number);
        RunResult result = resultOverride != null ? result(resultOverride, false)
                : result(text(build, "result"), build.path("building").asBoolean(false));
        Instant started = build.has("timestamp") ? Instant.ofEpochMilli(build.path("timestamp").asLong()) : null;
        long duration = build.path("duration").asLong(0);
        Instant finished = result == RunResult.RUNNING || started == null || duration <= 0
                ? null : started.plusMillis(duration);

        List<Stage> stages = markSkipped(stages(stagesJson, result), console);
        Map<String, String> logs = console == null ? Map.of() : splitConsole(console, stages);
        if (stages.isEmpty() && console != null) {
            stages = List.of(new Stage(CONSOLE_STAGE, "콘솔", 0, result, started, finished, List.of()));
        }

        List<String> messages = new ArrayList<>();
        String commit = null;
        String author = null;
        for (JsonNode set : build.path("changeSets")) {
            for (JsonNode item : set.path("items")) {
                messages.add(text(item, "msg"));
                commit = text(item, "commitId");
                author = text(item.path("author"), "fullName");
            }
        }
        Cause cause = cause(build);
        String trace = traces == null ? null : traces.resolve(messages, logs.values());

        Run run = new Run(
                Run.idOf(Source.JENKINS, null, job, externalId),
                Source.JENKINS, null, job, kind, externalId, number, result,
                commit, trace, null, cause.event(), cause.user() != null ? cause.user() : author,
                text(build, "description"), started, finished, text(build, "url"), stages);
        return new Mapped(run, logs);
    }

    /** push 로 받은 빌드의 잡 이름: url 의 /job/a/job/b/12/ → "a/b" */
    public static String jobFromUrl(String url) {
        if (url == null) {
            return null;
        }
        Matcher m = JOB_IN_URL.matcher(url);
        return m.find() ? m.group(1).replace("/job/", "/") : null;
    }

    static RunResult result(String value, boolean building) {
        if (building) {
            return RunResult.RUNNING;
        }
        if (value == null) {
            return RunResult.UNKNOWN;
        }
        return switch (value.toUpperCase()) {
            case "SUCCESS" -> RunResult.SUCCESS;
            case "FAILURE", "FAILED" -> RunResult.FAILURE;
            case "UNSTABLE" -> RunResult.UNSTABLE;
            case "ABORTED" -> RunResult.CANCELLED;
            case "NOT_BUILT", "NOT_EXECUTED" -> RunResult.NOT_BUILT;
            case "IN_PROGRESS", "PAUSED_PENDING_INPUT" -> RunResult.RUNNING;
            default -> RunResult.UNKNOWN;
        };
    }

    static List<Stage> stages(JsonNode describe, RunResult runResult) {
        List<Stage> stages = new ArrayList<>();
        if (describe == null) {
            return stages;
        }
        int order = 0;
        for (JsonNode s : describe.path("stages")) {
            RunResult r = result(text(s, "status"), false);
            if (r == RunResult.NOT_BUILT) {
                r = RunResult.SKIPPED;   // 실행되지 않은 단계
            }
            if (r == RunResult.RUNNING && runResult != RunResult.RUNNING) {
                r = RunResult.UNKNOWN;
            }
            Instant start = s.has("startTimeMillis") ? Instant.ofEpochMilli(s.path("startTimeMillis").asLong()) : null;
            Instant end = start == null || r == RunResult.RUNNING ? null
                    : start.plusMillis(s.path("durationMillis").asLong(0));
            stages.add(new Stage(s.path("id").asText(), text(s, "name"), order++, r,
                    r == RunResult.SKIPPED ? null : start, r == RunResult.SKIPPED ? null : end, List.of()));
        }
        return stages;
    }

    /**
     * wfapi 는 앞 단계 실패로 건너뛴 단계도 FAILED 로 준다. 콘솔의 "Stage "X" skipped due to …" 로 바로잡는다.
     * (그대로 두면 건너뛴 단계까지 실패로 잡혀 AI 분석이 한 번 더 돈다)
     */
    static List<Stage> markSkipped(List<Stage> stages, String console) {
        if (console == null || stages.isEmpty()) {
            return stages;
        }
        Set<String> skipped = new HashSet<>();
        Matcher m = STAGE_SKIPPED.matcher(console);
        while (m.find()) {
            skipped.add(m.group(1));
        }
        if (skipped.isEmpty()) {
            return stages;
        }
        return stages.stream()
                .map(s -> skipped.contains(s.name())
                        ? new Stage(s.id(), s.name(), s.order(), RunResult.SKIPPED, null, null, s.children())
                        : s)
                .toList();
    }

    /**
     * 콘솔을 "[Pipeline] { (단계 이름)" 줄로 나눠 단계 로그로 만든다.
     * 단계 정보가 없으면 전체를 "console" 단계 하나로. 첫 단계 앞의 줄은 첫 단계에 붙인다.
     */
    static Map<String, String> splitConsole(String console, List<Stage> stages) {
        Map<String, String> logs = new LinkedHashMap<>();
        if (stages.isEmpty()) {
            logs.put(CONSOLE_STAGE, console);
            return logs;
        }
        Map<String, String> idByName = new LinkedHashMap<>();
        stages.forEach(s -> idByName.putIfAbsent(s.name(), s.id()));
        Map<String, StringBuilder> parts = new LinkedHashMap<>();
        StringBuilder prelude = new StringBuilder();
        StringBuilder current = null;
        for (String line : console.split("\n", -1)) {
            Matcher m = STAGE_START.matcher(line);
            if (m.find() && idByName.containsKey(m.group(1))) {
                current = parts.computeIfAbsent(idByName.get(m.group(1)), k -> new StringBuilder());
            }
            (current == null ? prelude : current).append(line).append('\n');
        }
        if (parts.isEmpty()) {
            logs.put(stages.getFirst().id(), console);
            return logs;
        }
        boolean first = true;
        for (Map.Entry<String, StringBuilder> e : parts.entrySet()) {
            logs.put(e.getKey(), (first ? prelude.toString() : "") + e.getValue());
            first = false;
        }
        return logs;
    }

    private record Cause(String event, String user) {
    }

    private static Cause cause(JsonNode build) {
        for (JsonNode action : build.path("actions")) {
            for (JsonNode c : action.path("causes")) {
                String cls = String.valueOf(text(c, "_class"));
                if (cls.contains("UserIdCause")) {
                    return new Cause("manual", text(c, "userName"));
                }
                if (cls.contains("TimerTrigger")) {
                    return new Cause("timer", null);
                }
                if (cls.contains("SCMTrigger") || cls.contains("BranchEventCause") || cls.contains("GitHubPush")) {
                    return new Cause("scm", null);
                }
                if (cls.contains("UpstreamCause")) {
                    return new Cause("upstream", null);
                }
            }
        }
        return new Cause(null, null);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asText();
    }
}
