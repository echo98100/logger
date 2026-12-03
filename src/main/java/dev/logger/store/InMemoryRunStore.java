package dev.logger.store;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.RemovalCause;
import org.springframework.stereotype.Component;

import dev.logger.config.LoggerProperties;
import dev.logger.model.Failure;
import dev.logger.model.Run;

/**
 * Caffeine 메모리 저장소. 재시작하면 비어 있다.
 * <ul>
 *   <li>실행: 최대 {@code store.max-runs} 개, {@code store.retention} 지나면 삭제</li>
 *   <li>로그: 전체 {@code store.max-total-log-bytes} 안에서 오래 안 쓴 것부터 삭제 (문자 수 기준)</li>
 *   <li>실행이 삭제되면 그 실행의 로그와 실패 분석도 같이 삭제</li>
 * </ul>
 */
@Component
public class InMemoryRunStore implements RunStore {

    static final String TRUNCATED_MARKER = "… (앞부분 생략: 로그가 저장 한도를 넘음)\n";

    private static final Comparator<Run> RECENT_FIRST = Comparator
            .comparing(Run::startedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Run::id);

    private record LogKey(String runId, String stageId) {
    }

    private final Cache<String, Run> runs;
    private final Cache<LogKey, String> logs;
    private final Cache<String, List<Failure>> failures;
    private final int maxLogCharsPerStage;

    public InMemoryRunStore(LoggerProperties properties) {
        LoggerProperties.Store store = properties.store();
        this.maxLogCharsPerStage = (int) Math.min(Integer.MAX_VALUE, store.maxLogBytesPerStage().toBytes());
        this.logs = Caffeine.newBuilder()
                .executor(Runnable::run)
                .maximumWeight(store.maxTotalLogBytes().toBytes())
                .weigher((LogKey key, String text) -> text.length())
                .expireAfterWrite(store.retention())
                .build();
        this.failures = Caffeine.newBuilder()
                .executor(Runnable::run)
                .expireAfterWrite(store.retention())
                .build();
        this.runs = Caffeine.newBuilder()
                .executor(Runnable::run)
                .maximumSize(store.maxRuns())
                .expireAfterWrite(store.retention())
                .removalListener((String runId, Run run, RemovalCause cause) -> {
                    if (cause != RemovalCause.REPLACED) {
                        logs.asMap().keySet().removeIf(key -> key.runId().equals(runId));
                        failures.invalidate(runId);
                    }
                })
                .build();
    }

    @Override
    public void saveRun(Run run) {
        runs.put(run.id(), run);
    }

    @Override
    public Optional<Run> findRun(String runId) {
        return Optional.ofNullable(runs.getIfPresent(runId));
    }

    @Override
    public List<Run> listRuns(RunQuery query) {
        return sorted()
                .filter(run -> query.source() == null || run.source() == query.source())
                .filter(run -> query.result() == null || run.result() == query.result())
                .filter(run -> query.commitSha() == null || matchesSha(run, query.commitSha()))
                .limit(query.limit())
                .toList();
    }

    @Override
    public List<Run> allRuns() {
        return sorted().toList();
    }

    @Override
    public long countRuns() {
        return runs.estimatedSize();
    }

    @Override
    public void saveLog(String runId, String stageId, String text) {
        logs.put(new LogKey(runId, stageId), keepTail(text));
    }

    @Override
    public Optional<String> findLog(String runId, String stageId) {
        return Optional.ofNullable(logs.getIfPresent(new LogKey(runId, stageId)));
    }

    @Override
    public void saveFailures(String runId, List<Failure> list) {
        failures.put(runId, List.copyOf(list));
    }

    @Override
    public List<Failure> findFailures(String runId) {
        List<Failure> list = failures.getIfPresent(runId);
        return list == null ? List.of() : list;
    }

    @Override
    public void updateFailures(String runId, UnaryOperator<List<Failure>> update) {
        failures.asMap().compute(runId, (id, current) -> {
            List<Failure> next = update.apply(current == null ? List.of() : current);
            return next == null || next.isEmpty() ? null : List.copyOf(next);
        });
    }

    private Stream<Run> sorted() {
        return runs.asMap().values().stream().sorted(RECENT_FIRST);
    }

    private static boolean matchesSha(Run run, String prefix) {
        return (run.commitSha() != null && run.commitSha().startsWith(prefix))
                || (run.traceSha() != null && run.traceSha().startsWith(prefix));
    }

    /** 오류는 보통 로그 끝에 있으므로 넘치면 뒤쪽을 남긴다. 줄 중간에서 자르지 않는다. */
    private String keepTail(String text) {
        if (text.length() <= maxLogCharsPerStage) {
            return text;
        }
        int start = text.length() - maxLogCharsPerStage + TRUNCATED_MARKER.length();
        int nextLine = text.indexOf('\n', start);
        if (nextLine >= 0 && nextLine + 1 < text.length()) {
            start = nextLine + 1;
        }
        return TRUNCATED_MARKER + text.substring(start);
    }
}
