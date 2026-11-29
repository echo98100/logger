package dev.logger.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.resource.ResourceTransformer;
import org.springframework.web.servlet.resource.ResourceTransformerChain;
import org.springframework.web.servlet.resource.TransformedResource;

/**
 * {@code index.html} 의 {@code <base href="/">} 를 {@code <base href="{context-path}/">} 로 바꾼다.
 * 화면은 정적 파일·API·라우터 모두 이 base 를 기준으로 동작한다.
 */
class IndexHtmlBaseTransformer implements ResourceTransformer {

    private static final Pattern BASE_TAG = Pattern.compile("<base\\s+href=\"[^\"]*\"\\s*/?>");

    private final String baseTag;

    IndexHtmlBaseTransformer(String contextPath) {
        String path = contextPath == null ? "" : contextPath.replaceAll("/+$", "");
        this.baseTag = "<base href=\"" + path + "/\" />";
    }

    @Override
    public Resource transform(HttpServletRequest request, Resource resource, ResourceTransformerChain chain)
            throws IOException {
        Resource transformed = chain.transform(request, resource);
        if (!SpaFallbackResourceResolver.INDEX.equals(transformed.getFilename())) {
            return transformed;
        }
        String html = transformed.getContentAsString(StandardCharsets.UTF_8);
        String replaced = BASE_TAG.matcher(html).replaceFirst(Matcher.quoteReplacement(baseTag));
        return new TransformedResource(transformed, replaced.getBytes(StandardCharsets.UTF_8));
    }
}
