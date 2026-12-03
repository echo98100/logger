package dev.logger.analysis.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import dev.logger.TestFixtures;
import dev.logger.model.Failure.Category;
import dev.logger.model.Failure.Classification;

class OpenAiAnalyzerTest {

    private MockRestServiceServer server;
    private OpenAiAnalyzer analyzer;

    @BeforeEach
    void setUp() {
        var properties = TestFixtures.properties(Map.of(
                "llm.enabled", "true", "llm.api-key", "sk-test", "llm.base-url", "https://llm.test/v1"));
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        analyzer = new OpenAiAnalyzer(properties.llm(), builder, new ObjectMapper());
    }

    private static final LlmPrompt.Input INPUT = new LlmPrompt.Input("github-actions", "Frontend CI", "build", "Build",
            "feature/x", "pull_request", "src/a.tsx(4,30): error TS2307: Cannot find module './B'", null);

    @Test
    void 구조화_출력으로_요청하고_결과를_분류로_바꾼다() {
        String content = """
                {"category":"CODE","title":"모듈을 찾을 수 없음","keyLine":"  src/a.tsx(4,30): error TS2307: Cannot find module './B' ",
                 "cause":"없는 파일을 import 했어요.",
                 "fix":[{"text":"파일 경로를 확인해요.","command":null},{"text":"타입 검사","command":"npx tsc --noEmit"},
                        {"text":"스키마를 맞춰요","command":"스키마 확인"}],
                 "confidence":0.8,"toCheck":[]}
                """;
        String response = """
                {"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":%s}}],
                 "usage":{"prompt_tokens":900,"completion_tokens":200}}
                """.formatted(new ObjectMapper().valueToTree(content).toString());
        server.expect(requestTo("https://llm.test/v1/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer sk-test"))
                .andExpect(jsonPath("$.model").value("gpt-5-nano"))
                .andExpect(jsonPath("$.response_format.type").value("json_schema"))
                .andExpect(jsonPath("$.response_format.json_schema.strict").value(true))
                .andExpect(jsonPath("$.max_completion_tokens").value(1500))
                .andExpect(jsonPath("$.reasoning_effort").value("low"))
                .andExpect(jsonPath("$.messages[1].content").value(org.hamcrest.Matchers.containsString("<log>")))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        Classification c = analyzer.analyze(INPUT);

        server.verify();
        assertThat(c.category()).isEqualTo(Category.CODE);
        assertThat(c.keyLine()).isEqualTo("src/a.tsx(4,30): error TS2307: Cannot find module './B'");
        assertThat(c.fix()).hasSize(3);
        assertThat(c.fix().getFirst().command()).isNull();
        assertThat(c.fix().get(1).command()).isEqualTo("npx tsc --noEmit");
        assertThat(c.fix().get(2).command()).isNull();   // 설명 문장은 명령으로 보지 않는다
        assertThat(c.confidence()).isEqualTo(0.8);
    }

    @Test
    void 연결_오류도_LlmException_으로() {
        server.expect(requestTo("https://llm.test/v1/chat/completions"))
                .andRespond(request -> {
                    throw new java.net.SocketException("Connection reset");
                });
        assertThatThrownBy(() -> analyzer.analyze(INPUT))
                .isInstanceOf(LlmException.class).hasMessageContaining("연결하지 못했습니다");
    }

    @Test
    void 오류_응답은_메시지를_담아_던진다() {
        server.expect(requestTo("https://llm.test/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"message\":\"Incorrect API key provided\"}}"));
        assertThatThrownBy(() -> analyzer.analyze(INPUT))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("401").hasMessageContaining("Incorrect API key");
    }
}
