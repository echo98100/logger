package dev.logger.collect.github;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import dev.logger.config.LoggerProperties;

/**
 * GitHub REST API (Actions) 호출. 조회만 한다.
 * 필요한 토큰 권한: fine-grained PAT, 대상 저장소의 Actions: Read-only, Metadata: Read-only.
 */
public class GitHubClient {

    private final RestClient api;
    private final RestClient download;

    public GitHubClient(LoggerProperties.GitHub config, RestClient.Builder apiBuilder, RestClient.Builder downloadBuilder) {
        RestClient.Builder b = apiBuilder
                .baseUrl(config.apiUrl())
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .defaultHeader(HttpHeaders.USER_AGENT, "logger");
        if (StringUtils.hasText(config.token())) {
            b.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + config.token());
        }
        this.api = b.build();
        this.download = downloadBuilder.defaultHeader(HttpHeaders.USER_AGENT, "logger").build();
    }

    /** 최근 실행 (최신순) */
    public JsonNode listRuns(String owner, String repo, int perPage) {
        return api.get()
                .uri("/repos/{owner}/{repo}/actions/runs?per_page={n}", owner, repo, perPage)
                .retrieve()
                .body(JsonNode.class);
    }

    public JsonNode listJobs(String owner, String repo, long runId) {
        return api.get()
                .uri("/repos/{owner}/{repo}/actions/runs/{id}/jobs?per_page=100", owner, repo, runId)
                .retrieve()
                .body(JsonNode.class);
    }

    /**
     * job 로그 (텍스트). API 는 짧게 유효한 다운로드 주소로 302 를 돌려준다.
     * 그 주소에는 인증 헤더 없이 요청한다. 로그가 없으면(만료·진행 중) null.
     */
    public String jobLog(String owner, String repo, long jobId) {
        ResponseEntity<byte[]> first = api.get()
                .uri("/repos/{owner}/{repo}/actions/jobs/{id}/logs", owner, repo, jobId)
                .exchange((request, response) -> ResponseEntity.status(response.getStatusCode())
                        .headers(response.getHeaders())
                        .body(response.getStatusCode().is2xxSuccessful() ? response.getBody().readAllBytes() : null));
        HttpStatusCode status = first.getStatusCode();
        if (status.is2xxSuccessful() && first.getBody() != null) {
            return new String(first.getBody(), StandardCharsets.UTF_8);
        }
        URI location = first.getHeaders().getLocation();
        if (!status.is3xxRedirection() || location == null) {
            return null;
        }
        byte[] body = download.get().uri(location).retrieve().body(byte[].class);
        return body == null ? null : new String(body, StandardCharsets.UTF_8);
    }
}
