package dev.logger.ingest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import dev.logger.analysis.FailureAnalyzer;
import dev.logger.analysis.SecretMasker;
import dev.logger.model.Failure;
import dev.logger.model.Run;
import dev.logger.store.RunStore;

/**
 * 수집기·수신 API 가 공통으로 쓰는 저장 흐름: 마스킹 → 실행·로그 저장 → 실패 분석 저장.
 */
@Component
public class RunIngestor {

    private final RunStore store;
    private final SecretMasker masker;
    private final FailureAnalyzer analyzer;

    public RunIngestor(RunStore store, SecretMasker masker, FailureAnalyzer analyzer) {
        this.store = store;
        this.masker = masker;
        this.analyzer = analyzer;
    }

    /** @param stageLogs 단계 id → 원본 로그 (없는 단계는 빼고) */
    public void ingest(Run run, Map<String, String> stageLogs) {
        Map<String, String> masked = new LinkedHashMap<>();
        stageLogs.forEach((stageId, text) -> masked.put(stageId, masker.mask(text)));

        store.saveRun(run);
        masked.forEach((stageId, text) -> store.saveLog(run.id(), stageId, text));

        List<Failure> failures = analyzer.analyze(run, masked);
        if (!failures.isEmpty() || !store.findFailures(run.id()).isEmpty()) {
            store.saveFailures(run.id(), failures);
        }
    }
}
