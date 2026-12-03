package dev.logger.analysis;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import dev.logger.config.LoggerProperties;
import dev.logger.model.Failure.Category;
import dev.logger.model.Failure.Classification;
import dev.logger.model.Failure.ClassifiedBy;
import dev.logger.model.Failure.FixStep;
import dev.logger.model.Source;

/**
 * 정규식 규칙으로 알려진 실패를 분류한다. 사용자 규칙 → 기본 규칙 순서로, 처음 맞은 규칙을 쓴다.
 */
@Component
public class RuleEngine {

    private static final Logger log = LoggerFactory.getLogger(RuleEngine.class);
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z][A-Za-z0-9]*)}");
    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    /** 규칙이 맞은 결과. line 은 맞은 줄 (0부터) */
    public record Match(Classification classification, int line) {
    }

    private final List<Rule.Compiled> rules;

    @Autowired
    public RuleEngine(LoggerProperties properties) {
        List<Rule.Compiled> list = new ArrayList<>();
        String userFile = properties.analysis().rulesFile();
        if (StringUtils.hasText(userFile)) {
            Path path = Path.of(userFile);
            if (Files.exists(path)) {
                try (InputStream in = Files.newInputStream(path)) {
                    List<Rule.Compiled> user = load(in);
                    list.addAll(user);
                    log.info("사용자 규칙 {}개를 읽었습니다: {}", user.size(), path);
                } catch (IOException e) {
                    throw new UncheckedIOException("규칙 파일을 읽지 못했습니다: " + path, e);
                }
            } else {
                log.warn("규칙 파일이 없습니다 (건너뜀): {}", path);
            }
        }
        try (InputStream in = new ClassPathResource("rules/builtin.yaml").getInputStream()) {
            list.addAll(load(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        this.rules = List.copyOf(list);
    }

    RuleEngine(List<Rule> rules) {
        this.rules = rules.stream().map(Rule::compile).toList();
    }

    static List<Rule.Compiled> load(InputStream in) throws IOException {
        List<Rule> list = YAML.readValue(in, new TypeReference<List<Rule>>() { });
        return list == null ? List.of() : list.stream().map(Rule::compile).toList();
    }

    public int size() {
        return rules.size();
    }

    /**
     * @param stageName 단계 이름과 스텝 이름을 이어 붙인 값 (stage 조건에 쓴다)
     * @param lines     마스킹된 단계 로그
     */
    public Optional<Match> classify(Source source, String stageName, List<String> lines) {
        String text = String.join("\n", lines);
        for (Rule.Compiled compiled : rules) {
            Rule rule = compiled.rule();
            if (rule.source() != null && !rule.source().equalsIgnoreCase(source.id())) {
                continue;
            }
            if (compiled.stage() != null && (stageName == null || !compiled.stage().matcher(stageName).find())) {
                continue;
            }
            for (Pattern pattern : compiled.match()) {
                Matcher m = pattern.matcher(text);
                if (m.find()) {
                    Map<String, String> groups = groups(pattern, m);
                    return Optional.of(new Match(toClassification(rule, groups), lineOf(text, m.start())));
                }
            }
        }
        return Optional.empty();
    }

    private static Classification toClassification(Rule rule, Map<String, String> groups) {
        List<FixStep> fix = rule.fix() == null ? List.of() : rule.fix().stream()
                .map(f -> new FixStep(fill(f.text(), groups), fill(f.command(), groups)))
                .toList();
        List<String> toCheck = rule.toCheck() == null ? List.of()
                : rule.toCheck().stream().map(t -> fill(t, groups)).toList();
        return new Classification(ClassifiedBy.RULE, rule.id(),
                rule.category() == null ? Category.UNKNOWN : rule.category(),
                fill(rule.title(), groups), fill(rule.cause(), groups), fix, 1.0, toCheck);
    }

    private static Map<String, String> groups(Pattern pattern, Matcher m) {
        Map<String, String> groups = new HashMap<>();
        for (String name : pattern.namedGroups().keySet()) {
            String value = m.group(name);
            if (value != null) {
                groups.put(name, value.strip());
            }
        }
        return groups;
    }

    static String fill(String template, Map<String, String> groups) {
        if (template == null) {
            return null;
        }
        return PLACEHOLDER.matcher(template).replaceAll(m ->
                Matcher.quoteReplacement(groups.getOrDefault(m.group(1), m.group())));
    }

    private static int lineOf(String text, int offset) {
        int line = 0;
        for (int i = 0; i < offset; i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
