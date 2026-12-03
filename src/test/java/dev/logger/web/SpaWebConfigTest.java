package dev.logger.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

class SpaWebConfigTest {

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    class 루트_경로 {

        @Autowired
        MockMvc mvc;

        @Test
        void 화면_주소는_index_html_을_돌려준다() throws Exception {
            mvc.perform(get("/runs/abc"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("<base href=\"/\" />")));
        }

        @Test
        void index_html_은_매번_확인하고_해시가_붙은_파일은_오래_캐시한다() throws Exception {
            mvc.perform(get("/runs/abc"))
                    .andExpect(header().string("Cache-Control", "no-cache"));
            mvc.perform(get("/assets/app-1a2b3c.js"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("immutable")));
        }

        @Test
        void 없는_파일과_없는_API_는_404() throws Exception {
            mvc.perform(get("/assets/missing.js")).andExpect(status().isNotFound());
            mvc.perform(get("/api/nope")).andExpect(status().isNotFound());
        }

        @Test
        void API_는_그대로_동작한다() throws Exception {
            mvc.perform(get("/api/status"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.collectors[*].name", hasItems("github-actions", "jenkins")))
                    .andExpect(jsonPath("$.runCount").value(0));
            mvc.perform(get("/api/runs?source=jenkins&result=FAILURE")).andExpect(status().isOk());
            mvc.perform(get("/api/runs/unknown")).andExpect(status().isNotFound());
        }
    }

    @Nested
    @SpringBootTest(properties = "server.servlet.context-path=/ci")
    @AutoConfigureMockMvc
    class 하위_경로 {

        @Autowired
        MockMvc mvc;

        @Test
        void base_href_를_context_path_로_바꾼다() throws Exception {
            mvc.perform(get("/ci/runs/abc").contextPath("/ci"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("<base href=\"/ci/\" />")));
            // 루트는 Spring Boot welcome page 가 index.html 로 forward 한다 (MockMvc 는 forward 를 따라가지 않음)
            mvc.perform(get("/ci/").contextPath("/ci"))
                    .andExpect(status().isOk())
                    .andExpect(forwardedUrl("index.html"));
        }
    }
}
