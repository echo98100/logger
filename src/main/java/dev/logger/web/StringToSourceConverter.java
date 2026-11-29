package dev.logger.web;

import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

import dev.logger.model.Source;

/** 쿼리 파라미터 {@code source=github-actions} 를 {@link Source} 로 바꾼다. */
@Component
public class StringToSourceConverter implements Converter<String, Source> {

    @Override
    public Source convert(String value) {
        return Source.fromId(value);
    }
}
