package dev.logger.collect;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/** 켜진 수집기를 각자의 주기로 돌린다. 이전 수집이 끝나야 다음 주기가 시작된다. */
@Component
public class CollectorScheduler {

    private static final Logger log = LoggerFactory.getLogger(CollectorScheduler.class);

    private final List<Collector> collectors;
    private final TaskScheduler scheduler;

    public CollectorScheduler(List<Collector> collectors, TaskScheduler scheduler) {
        this.collectors = collectors;
        this.scheduler = scheduler;
    }

    public List<Collector> collectors() {
        return collectors;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        for (Collector collector : collectors) {
            if (!collector.enabled()) {
                log.info("수집기 {}: 설정이 없어 꺼 둠", collector.name());
                continue;
            }
            log.info("수집기 {}: {} 마다 수집", collector.name(), collector.pollInterval());
            scheduler.scheduleWithFixedDelay(() -> runSafely(collector), collector.pollInterval());
        }
    }

    private void runSafely(Collector collector) {
        try {
            collector.collect();
        } catch (RuntimeException e) {
            log.warn("수집기 {}: 수집 실패 ({})", collector.name(), e.toString(), e);
        }
    }
}
