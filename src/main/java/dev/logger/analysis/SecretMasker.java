package dev.logger.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import dev.logger.config.LoggerProperties;

/**
 * 로그를 저장·표시·LLM 전송하기 전에 토큰·키처럼 보이는 값을 *** 로 가린다.
 * GitHub Actions·Jenkins 의 자동 가림에만 의존하지 않기 위한 두 번째 안전장치.
 */
@Component
public class SecretMasker {

    static final String MASK = "***";

    /** 값 전체를 가리는 패턴 */
    private static final List<Pattern> WHOLE = List.of(
            Pattern.compile("gh[pousr]_[A-Za-z0-9]{20,}"),                       // GitHub 토큰
            Pattern.compile("github_pat_[A-Za-z0-9_]{20,}"),
            Pattern.compile("(?:AKIA|ASIA)[0-9A-Z]{16}"),                         // AWS 액세스 키
            Pattern.compile("sk-(?:proj-|ant-|svcacct-)?[A-Za-z0-9_-]{20,}"),     // OpenAI·Anthropic 키
            Pattern.compile("xox[abprs]-[A-Za-z0-9-]{10,}"),                      // Slack
            Pattern.compile("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"), // JWT·kubeconfig 토큰
            Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"));

    /** 키 이름은 남기고 값만 가리는 패턴 (그룹 1 = 남길 앞부분) */
    private static final List<Pattern> VALUE = List.of(
            Pattern.compile("(?i)(authorization:\\s*(?:bearer|basic|token)\\s+)\\S+"),
            Pattern.compile("(?i)((?:password|passwd|pwd|secret|token|api[_-]?key|access[_-]?key)\\s*[=:]\\s*\"?)[^\\s\"',;]{4,}"),
            Pattern.compile("(?i)(://[^/\\s:@]+:)[^@\\s/]+(?=@)"));             // URL 안의 비밀번호

    private final List<Pattern> extra = new ArrayList<>();

    public SecretMasker(LoggerProperties properties) {
        for (String pattern : properties.masking().extraPatterns()) {
            extra.add(Pattern.compile(pattern));
        }
    }

    public String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = text;
        for (Pattern p : WHOLE) {
            result = p.matcher(result).replaceAll(MASK);
        }
        for (Pattern p : extra) {
            result = p.matcher(result).replaceAll(MASK);
        }
        for (Pattern p : VALUE) {
            result = p.matcher(result).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + MASK));
        }
        return result;
    }
}
