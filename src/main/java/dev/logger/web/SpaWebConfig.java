package dev.logger.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * React 화면(classpath:/static) 서빙.
 * <ul>
 *   <li>파일이 있으면 그 파일, 없으면 {@code index.html} (화면 주소로 바로 들어오거나 새로고침할 때)</li>
 *   <li>{@code index.html} 의 {@code <base href>} 를 실행 중인 context-path 로 바꿔 준다
 *       → 이미지를 다시 빌드하지 않고 {@code /ci} 같은 하위 경로에 띄울 수 있다</li>
 * </ul>
 * Spring Boot 기본 정적 파일 매핑은 {@code spring.web.resources.add-mappings=false} 로 끄고 여기서만 처리한다.
 */
@Configuration
public class SpaWebConfig implements WebMvcConfigurer {

    private final String contextPath;

    public SpaWebConfig(@Value("${server.servlet.context-path:}") String contextPath) {
        this.contextPath = contextPath;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/")
                .resourceChain(true)
                .addResolver(new SpaFallbackResourceResolver())
                .addTransformer(new IndexHtmlBaseTransformer(contextPath));
    }
}
