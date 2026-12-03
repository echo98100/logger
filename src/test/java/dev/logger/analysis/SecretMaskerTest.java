package dev.logger.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.logger.TestFixtures;

class SecretMaskerTest {

    private final SecretMasker masker = new SecretMasker(TestFixtures.properties(Map.of(
            "masking.extra-patterns[0]", "internal-[0-9]{4}")));

    @Test
    void 토큰과_키를_가린다() {
        String log = """
                token ghp_abcdefghijklmnopqrstuvwxyz0123456789
                pat github_pat_11ABCDEFG0123456789_abcdefghijklmnop
                aws AKIAIOSFODNN7EXAMPLE
                openai sk-proj-abcdefghijklmnopqrstuvwxyz012345
                jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U
                Authorization: Bearer abc.def.ghi
                DB_PASSWORD=supersecret123
                url https://user:pa55word@example.com/repo.git
                id internal-1234
                """;

        String masked = masker.mask(log);

        assertThat(masked)
                .doesNotContain("ghp_abc", "github_pat_11", "AKIAIOSFODNN7EXAMPLE", "sk-proj-abc", "eyJhbGci",
                        "abc.def.ghi", "supersecret123", "pa55word", "internal-1234")
                .contains("Authorization: Bearer ***", "DB_PASSWORD=***", "https://user:***@example.com");
    }

    @Test
    void 평범한_로그는_그대로_둔다() {
        String log = "BUILD SUCCESSFUL in 12s\nSecret source: Actions\nContents: read";
        assertThat(masker.mask(log)).isEqualTo(log);
    }
}
