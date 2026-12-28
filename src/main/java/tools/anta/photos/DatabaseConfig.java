package tools.anta.photos;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Starts the bundled PostgreSQL, unless a database URL was given. */
@Configuration
class DatabaseConfig {

    @Bean
    @ConditionalOnExpression("'${photos.database-url:}'.isEmpty()")
    BundledPostgres bundledPostgres(PhotosProperties properties) throws IOException {
        return BundledPostgres.open(properties.dataDir().toAbsolutePath());
    }

    @Bean
    HikariDataSource dataSource(PhotosProperties properties, ObjectProvider<BundledPostgres> bundled) {
        BundledPostgres postgres = bundled.getIfAvailable();
        HikariDataSource source = new HikariDataSource();
        source.setJdbcUrl(postgres == null ? properties.databaseUrl() : postgres.url());
        return source;
    }
}
