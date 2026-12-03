package br.com.salgados.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * {@link Clock} injetável. Usado só pelos serviços novos do M6; os anteriores continuam com
 * {@code LocalDate.now()}. Testes podem trocar por {@code Clock.fixed(...)}.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}
