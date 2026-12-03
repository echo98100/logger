package dev.logger.analysis;

import java.util.List;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import dev.logger.model.Failure.Category;

/**
 * 실패 분류 규칙 (YAML 한 항목).
 *
 * <pre>
 * - id: gradle-test-failed
 *   source: github-actions      # 생략하면 모든 출처
 *   stage: "build|test"          # 단계·스텝 이름 정규식. 생략하면 모든 단계
 *   match:                       # 하나라도 맞으면 적용. 이름 있는 그룹은 {이름} 으로 문장에 넣을 수 있다
 *     - '(?m)^(?&lt;test&gt;\S+) > (?&lt;method&gt;.+) FAILED$'
 *   category: CODE               # CODE | CONFIG | INFRA
 *   title: "테스트 실패: {test} > {method}"
 *   cause: "..."
 *   fix:
 *     - text: "..."
 *       command: "..."
 *   toCheck: ["..."]
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record Rule(
        String id,
        String source,
        String stage,
        List<String> match,
        Category category,
        String title,
        String cause,
        List<Fix> fix,
        List<String> toCheck) {

    public record Fix(String text, String command) {
    }

    /** 미리 컴파일한 규칙 */
    public record Compiled(Rule rule, Pattern stage, List<Pattern> match) {
    }

    public Compiled compile() {
        if (id == null || match == null || match.isEmpty() || title == null) {
            throw new IllegalArgumentException("규칙에는 id, match, title 이 필요합니다: " + id);
        }
        return new Compiled(this,
                stage == null ? null : Pattern.compile(stage, Pattern.CASE_INSENSITIVE),
                match.stream().map(Pattern::compile).toList());
    }
}
