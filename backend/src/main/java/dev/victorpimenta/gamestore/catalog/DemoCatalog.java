package dev.victorpimenta.gamestore.catalog;

import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

/** Seeds demo products when asked to. Not a migration, so a real store can simply leave it off. */
@Component
class DemoCatalog implements ApplicationRunner {

  private final boolean enabled;
  private final DataSource dataSource;

  DemoCatalog(@Value("${app.demo-seed}") boolean enabled, DataSource dataSource) {
    this.enabled = enabled;
    this.dataSource = dataSource;
  }

  @Override
  public void run(ApplicationArguments args) {
    if (enabled) {
      new ResourceDatabasePopulator(new ClassPathResource("demo-catalog.sql")).execute(dataSource);
    }
  }
}
