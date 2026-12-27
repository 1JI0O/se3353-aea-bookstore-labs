package org.sjtu.se.bookstore.config;

import org.neo4j.cypherdsl.core.renderer.Dialect;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionManager;
import org.springframework.transaction.annotation.TransactionManagementConfigurer;

/**
 * Spring Data JPA and Spring Data Neo4j each register a TransactionManager bean
 * ({@code transactionManager} and {@code neo4jTransactionManager}). Declaring JPA's manager
 * as the default keeps plain {@code @Transactional} annotations on MySQL services unambiguous,
 * while {@code Neo4jRepository} continues to use {@code neo4jTransactionManager}.
 */
@Configuration
public class DualStoreTransactionConfig implements TransactionManagementConfigurer {

    private final PlatformTransactionManager jpaTransactionManager;

    public DualStoreTransactionConfig(@Qualifier("transactionManager") PlatformTransactionManager jpaTransactionManager) {
        this.jpaTransactionManager = jpaTransactionManager;
    }

    @Override
    public TransactionManager annotationDrivenTransactionManager() {
        return jpaTransactionManager;
    }

    /** Emit Neo4j 5 Cypher (elementId) from Spring Data Neo4j to avoid id() deprecation warnings. */
    @Bean
    public org.neo4j.cypherdsl.core.renderer.Configuration cypherDslConfiguration() {
        return org.neo4j.cypherdsl.core.renderer.Configuration.newConfig()
                .withDialect(Dialect.NEO4J_5)
                .build();
    }
}
