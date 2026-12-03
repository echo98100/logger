package dev.logger.collect.jenkins;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import dev.logger.model.Run;
import dev.logger.model.RunResult;
import dev.logger.store.RunStore;

@SpringBootTest(properties = {
        "logger.jenkins.mode=push",
        "logger.jenkins.ingest-token=s3cret-token",
        "logger.jenkins.kinds.team/deploy=DEPLOY"})
@AutoConfigureMockMvc
class JenkinsIngestControllerTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    RunStore store;

    private static MockMultipartFile part(String name, String body) {
        return new MockMultipartFile(name, name, "text/plain", body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void 토큰이_맞으면_받아서_분석까지_저장한다() throws Exception {
        mvc.perform(multipart("/api/ingest/jenkins")
                        .file(part("build", JenkinsMapperTest.BUILD.replace("\"FAILURE\"", "null")
                                .replace("\"building\": false", "\"building\": true")))
                        .file(part("stages", JenkinsMapperTest.STAGES))
                        .file(part("console", JenkinsMapperTest.CONSOLE))
                        .file(part("result", "FAILURE"))
                        .header("Authorization", "Bearer s3cret-token"))
                .andExpect(status().isAccepted());

        Run run = store.findRun(Run.idOf(dev.logger.model.Source.JENKINS, null, "team/deploy", "142")).orElseThrow();
        assertThat(run.result()).isEqualTo(RunResult.FAILURE);   // building 이어도 result 를 따른다
        assertThat(store.findFailures(run.id())).singleElement()
                .satisfies(f -> assertThat(f.classification().ruleId()).isEqualTo("rollout-deadline-exceeded"));
    }

    @Test
    void 토큰이_틀리면_거부한다() throws Exception {
        mvc.perform(multipart("/api/ingest/jenkins")
                        .file(part("build", JenkinsMapperTest.BUILD))
                        .header("Authorization", "Bearer wrong"))
                .andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/ingest/jenkins").file(part("build", JenkinsMapperTest.BUILD)))
                .andExpect(status().isUnauthorized());
    }
}
