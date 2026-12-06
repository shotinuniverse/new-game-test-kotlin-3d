package game.server

import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile

/**
 * Профиль postgres не должен подхватывать миграции H2 из classpath:db/migration.
 * Свойство locations иногда дополняет список из application.yml, а не заменяет его.
 */
@Profile("postgres")
@Configuration
class PostgresFlywayConfig {
    @Bean
    fun postgresFlywayLocations(): FlywayConfigurationCustomizer =
        FlywayConfigurationCustomizer { config ->
            config.locations("classpath:db/postgresql")
        }
}
