package org.sjtu.se.bookstore;

import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.test.context.SpringBootTest;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Real embedded Tomcat with H2 instead of MySQL. Every class with this annotation shares one
 * cached application context. The Neo4j driver connects lazily, so non-graph tests need no Neo4j.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:assignment10;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "security.jwt.secret=" + HttpIntegrationTest.JWT_SECRET, "security.jwt.issuer=test-issuer",
        "bookstore.query-delay-ms=50",
        "spring.neo4j.uri=${NEO4J_TEST_URI:bolt://localhost:7687}",
        "spring.neo4j.authentication.username=${NEO4J_USERNAME:neo4j}",
        "spring.neo4j.authentication.password=${NEO4J_PASSWORD:bookstore123456}"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public @interface HttpIntegrationTest {

    /** Same key as JwtServiceTest.SECRET, so tests can sign their own (expired, tampered...) tokens. */
    String JWT_SECRET = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
}
