package org.sjtu.se.bookstore;

import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Real embedded Tomcat, H2 instead of MySQL and an in-process Kafka broker. Every class with
 * this annotation shares one cached application context, so the broker starts only once.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:assignment5;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "security.jwt.secret=" + HttpIntegrationTest.JWT_SECRET, "security.jwt.issuer=test-issuer",
        "bookstore.query-delay-ms=50",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "bookstore.order.processing-delay-ms=" + HttpIntegrationTest.PROCESSING_DELAY_MS
})
@EmbeddedKafka(partitions = 3, topics = "order-events")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public @interface HttpIntegrationTest {

    /** Same key as JwtServiceTest.SECRET, so tests can sign their own (expired, tampered...) tokens. */
    String JWT_SECRET = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

    long PROCESSING_DELAY_MS = 1500;
}
