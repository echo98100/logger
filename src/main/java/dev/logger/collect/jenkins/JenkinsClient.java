package dev.logger.collect.jenkins;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import dev.logger.config.LoggerProperties;

/** Jenkins REST API 조회 (pull 모드). 조회만 하므로 CSRF crumb 는 필요 없다. */
public class JenkinsClient {

    static final String BUILD_TREE = "number,url,result,building,timestamp,duration,description,fullDisplayName,"
            + "actions[causes[_class,shortDescription,userId,userName]],"
            + "changeSets[items[commitId,msg,author[fullName]]]";

    private final RestClient api;

    public JenkinsClient(LoggerProperties.Jenkins config, RestClient.Builder builder) {
        RestClient.Builder b = builder.defaultHeader(HttpHeaders.USER_AGENT, "logger");
        if (StringUtils.hasText(config.url())) {
            b.baseUrl(config.url().replaceAll("/+$", ""));
        }
        if (StringUtils.hasText(config.username()) && StringUtils.hasText(config.apiToken())) {
            String basic = Base64.getEncoder().encodeToString(
                    (config.username() + ":" + config.apiToken()).getBytes(StandardCharsets.UTF_8));
            b.defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + basic);
        }
        this.api = b.build();
    }

    /** "folder/job" → "/job/folder/job/job" */
    static String jobPath(String job) {
        return Arrays.stream(job.split("/"))
                .filter(s -> !s.isBlank())
                .map(s -> "/job/" + s)
                .collect(Collectors.joining());
    }

    public JsonNode builds(String job, int limit) {
        return api.get()
                // {0,10} 은 URI 템플릿 변수로 읽히므로 값으로 넘겨 인코딩되게 한다
                .uri(jobPath(job) + "/api/json?tree={tree}", "builds[number,building,result]{0," + limit + "}")
                .retrieve()
                .body(JsonNode.class);
    }

    public JsonNode build(String job, long number) {
        return api.get()
                .uri(jobPath(job) + "/" + number + "/api/json?tree={tree}", BUILD_TREE)
                .retrieve()
                .body(JsonNode.class);
    }

    /** Pipeline Stage View 플러그인이 없으면 null */
    public JsonNode stages(String job, long number) {
        try {
            return api.get().uri(jobPath(job) + "/" + number + "/wfapi/describe").retrieve().body(JsonNode.class);
        } catch (HttpClientErrorException.NotFound e) {
            return null;
        }
    }

    public String console(String job, long number) {
        return api.get().uri(jobPath(job) + "/" + number + "/consoleText").retrieve().body(String.class);
    }
}
