package dev.logger.collect;

import java.time.Duration;

/**
 * 출처 하나에서 실행을 가져와 {@link dev.logger.store.RunStore} 에 넣는 수집기 (pull 방식).
 * {@link CollectorScheduler} 가 {@link #pollInterval()} 마다 {@link #collect()} 를 부른다.
 */
public interface Collector {

    /** 화면·로그에 쓰는 이름 (예: github-actions). */
    String name();

    /** 설정이 갖춰졌는지. false 면 스케줄하지 않는다. */
    boolean enabled();

    Duration pollInterval();

    /** 한 번 수집한다. 예외를 던져도 다음 주기에 다시 불린다. */
    void collect();
}
