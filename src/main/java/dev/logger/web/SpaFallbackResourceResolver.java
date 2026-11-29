package dev.logger.web;

import java.io.IOException;
import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * 요청한 파일이 없으면 {@code index.html} 을 돌려준다 (SPA fallback).
 * 단, API 경로와 확장자가 있는 경로(없는 js·css 등)는 그대로 404.
 */
class SpaFallbackResourceResolver extends PathResourceResolver {

    static final String INDEX = "index.html";
    private static final List<String> NO_FALLBACK_PREFIXES = List.of("api/", "actuator/");

    @Override
    protected Resource getResource(String resourcePath, Resource location) throws IOException {
        Resource resource = super.getResource(resourcePath, location);
        if (resource != null) {
            return resource;
        }
        if (NO_FALLBACK_PREFIXES.stream().anyMatch(resourcePath::startsWith) || hasExtension(resourcePath)) {
            return null;
        }
        return super.getResource(INDEX, location);
    }

    private static boolean hasExtension(String path) {
        String lastSegment = path.substring(path.lastIndexOf('/') + 1);
        return lastSegment.contains(".");
    }
}
