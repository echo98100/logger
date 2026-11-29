package dev.logger.demo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import dev.logger.insight.RunInsights;
import dev.logger.insight.Views.Overview;
import dev.logger.insight.Views.RunItem;
import dev.logger.store.RunStore;

@SpringBootTest
@ActiveProfiles("demo")
class DemoDataLoaderTest {

    @Autowired
    RunStore store;

    @Autowired
    RunInsights insights;

    @Test
    void 데모_데이터로_화면의_주요_상태가_모두_나온다() {
        Overview overview = insights.overview();

        assertThat(store.countRuns()).isEqualTo(18);
        assertThat(overview.stats().failingPipelines()).isEqualTo(3);   // Backend CI, Frontend CI, shop-deploy
        assertThat(overview.recentProblems()).anyMatch(item -> item.resolvedBy() != null);
        assertThat(overview.recentProblems()).anyMatch(item -> item.failure() != null && item.failure().classification() == null);
        for (RunItem item : overview.recentProblems()) {
            assertThat(item.failure()).as("실패 분석: %s #%d", item.run().pipeline(), item.run().number()).isNotNull();
            assertThat(store.findLog(item.run().id(), item.failure().stageId())).isPresent();
            assertThat(item.failure().excerpt().text()).isNotBlank();
        }
    }
}
