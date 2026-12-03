package dev.logger.api;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import dev.logger.analysis.llm.LlmException;
import dev.logger.analysis.llm.LlmService;

@RestController
public class AnalysisController {

    private final LlmService llm;

    public AnalysisController(LlmService llm) {
        this.llm = llm;
    }

    /** 실패를 LLM 으로 분석한다 (자동 분석 대상이 아니었거나 실패했을 때 화면의 버튼으로). */
    @PostMapping("/api/runs/{runId}/failures/{index}/analyze")
    public ResponseEntity<?> analyze(@PathVariable String runId, @PathVariable int index) {
        try {
            return ResponseEntity.ok(llm.analyze(runId, index));
        } catch (IllegalArgumentException e) {
            return error(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalStateException e) {
            return error(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        } catch (LlmService.LimitExceeded e) {
            return error(HttpStatus.TOO_MANY_REQUESTS, e.getMessage());
        } catch (LlmException e) {
            return error(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
