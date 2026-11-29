package dev.logger.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /** "지금" 을 한곳에서 정한다 (테스트에서 고정 시각으로 바꿀 수 있게). */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
