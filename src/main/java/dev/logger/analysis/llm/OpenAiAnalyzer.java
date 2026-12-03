package dev.logger.analysis.llm;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import dev.logger.config.LoggerProperties;
import dev.logger.model.Failure.Category;
import dev.logger.model.Failure.Classification;
import dev.logger.model.Failure.FixStep;

/**
 * OpenAI Chat Completions ({@code POST {base-url}/chat/completions}) 로 분석한다.
 * 구조화 출력(response_format json_schema, strict)으로 화면이 쓰는 모양 그대로 받는다.
 * 같은 형식을 따르는 호환 API 라면 base-url 만 바꿔 쓸 수 있다.
 */
public class OpenAiAnalyzer implements LlmAnalyzer {

    private static final Logger log = LoggerFactory.getLogger(OpenAiAnalyzer.class);

    private final LoggerProperties.Llm config;
    private final RestClient api;
    private final ObjectMapper json;

    public OpenAiAnalyzer(LoggerProperties.Llm config, RestClient.Builder builder, ObjectMapper json) {
        this.config = config;
        this.json = json;
        this.api = builder
                .baseUrl(config.baseUrl().replaceAll("/+$", ""))
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + config.apiKey())
                .build();
    }

    @Override
    public String provider() {
        return "openai";
    }

    @Override
    public Classification analyze(LlmPrompt.Input input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.model());
        body.put("messages", List.of(
                Map.of("role", "system", "content", LlmPrompt.SYSTEM),
                Map.of("role", "user", "content", LlmPrompt.user(input))));
        body.put("response_format", Map.of(
                "type", "json_schema",
                "json_schema", Map.of("name", "ci_failure_analysis", "strict", true, "schema", LlmPrompt.schema())));
        body.put("max_completion_tokens", config.maxOutputTokens());
        if (StringUtils.hasText(config.reasoningEffort())) {
            body.put("reasoning_effort", config.reasoningEffort());
        }

        JsonNode response;
        try {
            response = api.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new LlmException("OpenAI 호출 실패 (" + e.getStatusCode().value() + "): " + errorMessage(e), e);
        } catch (RestClientException e) {
            throw new LlmException("OpenAI 에 연결하지 못했습니다: " + e.getMessage(), e);
        }
        if (response == null) {
            throw new LlmException("OpenAI 응답이 비어 있습니다");
        }

        JsonNode usage = response.path("usage");
        log.info("llm openai {}: 입력 {} / 출력 {} 토큰 (캐시 {})", config.model(),
                usage.path("prompt_tokens").asInt(), usage.path("completion_tokens").asInt(),
                usage.path("prompt_tokens_details").path("cached_tokens").asInt());

        JsonNode choice = response.path("choices").path(0);
        JsonNode message = choice.path("message");
        if (message.hasNonNull("refusal")) {
            throw new LlmException("모델이 분석을 거절했습니다: " + message.path("refusal").asText());
        }
        if ("length".equals(choice.path("finish_reason").asText())) {
            throw new LlmException("응답이 길이 제한에 걸렸습니다. logger.llm.max-output-tokens 를 늘리세요.");
        }
        String content = message.path("content").asText(null);
        if (content == null) {
            throw new LlmException("응답에 내용이 없습니다");
        }
        try {
            return toClassification(json.readTree(content));
        } catch (Exception e) {
            throw new LlmException("응답 JSON 을 해석하지 못했습니다", e);
        }
    }

    static Classification toClassification(JsonNode node) {
        List<FixStep> fix = new ArrayList<>();
        for (JsonNode f : node.path("fix")) {
            String command = f.path("command").isNull() ? null : f.path("command").asText(null);
            fix.add(new FixStep(f.path("text").asText(), looksLikeCommand(command) ? command.strip() : null));
        }
        List<String> toCheck = new ArrayList<>();
        node.path("toCheck").forEach(t -> toCheck.add(t.asText()));
        Category category;
        try {
            category = Category.valueOf(node.path("category").asText("UNKNOWN"));
        } catch (IllegalArgumentException e) {
            category = Category.UNKNOWN;
        }
        double confidence = Math.max(0, Math.min(1, node.path("confidence").asDouble(0.5)));
        String keyLine = node.path("keyLine").isNull() ? null : node.path("keyLine").asText(null);
        return new Classification(category, node.path("title").asText(),
                StringUtils.hasText(keyLine) ? keyLine.strip() : null,
                node.path("cause").asText(), fix, confidence, toCheck);
    }

    /** 모델이 명령 칸에 설명 문장("스키마 확인" 등)을 넣는 경우를 거른다. 명령은 영문·경로·기호로 시작한다. */
    static boolean looksLikeCommand(String command) {
        return StringUtils.hasText(command) && command.strip().matches("^[A-Za-z0-9./~$_\\-].*");
    }

    private String errorMessage(RestClientResponseException e) {
        try {
            return json.readTree(e.getResponseBodyAsString()).path("error").path("message").asText(e.getStatusText());
        } catch (Exception ignored) {
            return e.getStatusText();
        }
    }
}
