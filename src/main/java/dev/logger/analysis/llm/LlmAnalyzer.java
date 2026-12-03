package dev.logger.analysis.llm;

import dev.logger.model.Failure.Classification;

/** LLM 제공자 하나. 새 제공자는 이 인터페이스를 구현하고 logger.llm.provider 로 고른다. */
public interface LlmAnalyzer {

    /** 설정의 provider 값 (예: openai) */
    String provider();

    /**
     * @return 분류 결과 (by = LLM)
     * @throws LlmException 호출 실패·거절·형식 오류
     */
    Classification analyze(LlmPrompt.Input input);
}
