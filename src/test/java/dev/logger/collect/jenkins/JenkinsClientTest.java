package dev.logger.collect.jenkins;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.hamcrest.Matchers.startsWith;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import dev.logger.TestFixtures;
import dev.logger.config.LoggerProperties;

class JenkinsClientTest {

    @Test
    void buildsQueryWithRangeIsEncodedNotTreatedAsTemplate() {
        LoggerProperties properties = TestFixtures.properties(Map.of(
                "jenkins.url", "http://jenkins.test/",
                "jenkins.username", "bot",
                "jenkins.api-token", "t0ken"));
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        JenkinsClient client = new JenkinsClient(properties.jenkins(), builder);

        String tree = "builds[number,building,result]{0,10}";
        server.expect(requestTo(startsWith("http://jenkins.test/job/team/job/deploy/api/json?tree=")))
                .andExpect(queryParam("tree", URLEncoder.encode(tree, StandardCharsets.UTF_8)))
                .andExpect(header(HttpHeaders.AUTHORIZATION, startsWith("Basic ")))
                .andRespond(withSuccess("{\"builds\":[{\"number\":7}]}", MediaType.APPLICATION_JSON));

        assertThat(client.builds("team/deploy", 10).path("builds").get(0).path("number").asInt()).isEqualTo(7);
        server.verify();
    }
}
