package dev.logger.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import dev.logger.collect.github.GitHubClient;
import dev.logger.collect.jenkins.JenkinsClient;

/**
 * 외부 API 클라이언트. 리다이렉트는 따라가지 않는다
 * (GitHub 로그 다운로드는 직접 처리해서 인증 헤더가 다른 호스트로 넘어가지 않게 한다).
 */
@Configuration
public class HttpClientsConfig {

    private static RestClient.Builder builder(Duration readTimeout) {
        HttpClient http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().requestFactory(factory);
    }

    @Bean
    public GitHubClient gitHubClient(LoggerProperties properties) {
        return new GitHubClient(properties.github(), builder(Duration.ofSeconds(30)), builder(Duration.ofSeconds(60)));
    }

    @Bean
    public JenkinsClient jenkinsClient(LoggerProperties properties) {
        return new JenkinsClient(properties.jenkins(), builder(Duration.ofSeconds(30)));
    }

    /**
     * LLM 호출용. 응답이 늦을 수 있어 읽기 시간을 넉넉히.
     * 본문을 모아서 Content-Length 를 붙여 보낸다 (chunked 를 받지 않는 호환 API·프록시 대비).
     */
    @Bean
    public RestClient.Builder llmRestClientBuilder(LoggerProperties properties) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.llm().timeout());
        return RestClient.builder().requestFactory(new BufferingClientHttpRequestFactory(factory));
    }
}
