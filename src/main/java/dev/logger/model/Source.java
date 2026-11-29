package dev.logger.model;

import java.util.Arrays;

import com.fasterxml.jackson.annotation.JsonValue;

/** 실행이 어디서 왔는지. */
public enum Source {
    GITHUB_ACTIONS("github-actions"),
    JENKINS("jenkins");

    private final String id;

    Source(String id) {
        this.id = id;
    }

    @JsonValue
    public String id() {
        return id;
    }

    public static Source fromId(String id) {
        return Arrays.stream(values())
                .filter(s -> s.id.equalsIgnoreCase(id) || s.name().equalsIgnoreCase(id))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("알 수 없는 source: " + id));
    }
}
