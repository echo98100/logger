package dev.logger.collect.jenkins;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import dev.logger.config.LoggerProperties;
import dev.logger.ingest.RunIngestor;
import dev.logger.ingest.TraceResolver;
import dev.logger.model.PipelineKind;

/**
 * Jenkins push 수신. Jenkinsfile 의 post { always { … } } 에서 자기 API 응답을 그대로 보낸다 (README 참고).
 * <pre>
 * POST /api/ingest/jenkins   (multipart)
 *   Authorization: Bearer {logger.jenkins.ingest-token}
 *   build   = ${BUILD_URL}api/json 응답 (필수)
 *   console = ${BUILD_URL}consoleText (선택)
 *   stages  = ${BUILD_URL}wfapi/describe 응답 (선택)
 *   result  = currentBuild.currentResult (선택, 빌드가 아직 안 끝났을 때)
 * </pre>
 */
@RestController
public class JenkinsIngestController {

    private static final Logger log = LoggerFactory.getLogger(JenkinsIngestController.class);
    private static final long MAX_CONSOLE_BYTES = 10L * 1024 * 1024;

    private final LoggerProperties.Jenkins config;
    private final RunIngestor ingestor;
    private final TraceResolver traces;
    private final ObjectMapper json;

    public JenkinsIngestController(LoggerProperties properties, RunIngestor ingestor, TraceResolver traces,
            ObjectMapper json) {
        this.config = properties.jenkins();
        this.ingestor = ingestor;
        this.traces = traces;
        this.json = json;
    }

    @PostMapping("/api/ingest/jenkins")
    public ResponseEntity<Map<String, String>> ingest(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestPart("build") MultipartFile build,
            @RequestPart(value = "console", required = false) MultipartFile console,
            @RequestPart(value = "stages", required = false) MultipartFile stages,
            @RequestPart(value = "result", required = false) String result) throws Exception {
        if (!config.pushEnabled()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "push 수신이 꺼져 있습니다"));
        }
        if (!authorized(authorization)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "토큰이 맞지 않습니다"));
        }
        JsonNode buildJson = json.readTree(build.getBytes());
        String job = JenkinsMapper.jobFromUrl(buildJson.path("url").asText(null));
        if (job == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "build.url 에서 잡 이름을 찾지 못했습니다"));
        }
        if (console != null && console.getSize() > MAX_CONSOLE_BYTES) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("error", "콘솔 로그가 너무 큽니다"));
        }
        JsonNode stagesJson = stages == null ? null : json.readTree(stages.getBytes());
        String consoleText = console == null ? null : new String(console.getBytes(), StandardCharsets.UTF_8);
        PipelineKind kind = config.kinds().getOrDefault(job, PipelineKind.OTHER);

        JenkinsMapper.Mapped mapped = JenkinsMapper.map(job, kind, buildJson, stagesJson, consoleText,
                blankToNull(result), traces);
        ingestor.ingest(mapped.run(), mapped.logs());
        log.info("jenkins push: {} #{} ({})", job, mapped.run().number(), mapped.run().result());
        return ResponseEntity.accepted().body(Map.of("runId", mapped.run().id()));
    }

    private boolean authorized(String header) {
        if (header == null || !header.startsWith("Bearer ")) {
            return false;
        }
        byte[] given = header.substring(7).trim().getBytes(StandardCharsets.UTF_8);
        byte[] expected = config.ingestToken().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(given, expected);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
