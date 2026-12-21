package org.synanton.testsupport.syntology;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.cassandra.CassandraAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.synanton.syntology.app.DemoDataLoader;
import org.synanton.syntology.app.SyntologyApplication;

/** Minimal embedded Syntology context for cross-module binding integration tests. */
@SpringBootConfiguration
@EnableAutoConfiguration(exclude = {
        CassandraAutoConfiguration.class,
        KafkaAutoConfiguration.class
})
@ComponentScan(
        basePackages = "org.synanton.syntology",
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = {SyntologyApplication.class, DemoDataLoader.class}))
public class SyntologyEmbeddedTestApplication {
}
