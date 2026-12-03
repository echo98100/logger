package dev.logger.ingest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import dev.logger.analysis.FailureAnalyzer;
import dev.logger.analysis.SecretMasker;
import dev.logger.analysis.llm.LlmService;
import dev.logger.model.Failure;
import dev.logger.model.Run;
import dev.logger.store.RunStore;

/**
 * 수집기·수신 API 가 공통으로 쓰는 저장 흐름: 마스킹 → 실행·로그 저장 → 실패 구간 저장 → LLM 자동 분석 요청.
 */
@Component
public class RunIngestor {

    private final RunStore store;
    private final SecretMasker masker;
    private final FailureAnalyzer analyzer;
    private final LlmService llm;

    public RunIngestor(RunStore store, SecretMasker masker, FailureAnalyzer analyzer, LlmService llm) {
        this.store = store;
        this.masker = masker;
        this.analyzer = analyzer;
        this.llm = llm;
    }

    /** @param stageLogs 단계 id → 원본 로그 (없는 단계는 빼고) */
    public void ingest(Run run, Map<String, String> stageLogs) {
        Map<String, String> masked = new LinkedHashMap<>();
        stageLogs.forEach((stageId, text) -> masked.put(stageId, masker.mask(text)));

        store.saveRun(run);
        masked.forEach((stageId, text) -> store.saveLog(run.id(), stageId, text));

        List<Failure> found = analyzer.analyze(run, masked);
        store.updateFailures(run.id(), existing -> found.stream()
                .map(f -> existing.stream().filter(f::sameAs).findFirst()   // 다시 수집돼도 분석 결과는 유지
                        .map(old -> f.with(old.analysis(), old.analysisNote(), old.classification()))
                        .orElse(f))
                .toList());
        if (!found.isEmpty()) {
            llm.autoAnalyze(run);
        }
    }
}
