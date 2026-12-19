package org.synanton.relix;

import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.synanton.relix.adapter.out.graph.neo4j.DriverCypherExecutor;
import org.testcontainers.containers.Neo4jContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.Map;

/**
 * Shared Neo4j fixture for the relix test JVM.
 *
 * <p>One container and one driver are started lazily and reused by all classes.
 * Each test class calls {@link #reset()} before its tests; the relix test task
 * already pins one fork and disables parallel test execution.
 */
public final class RelixNeo4jTestSupport {

    private static final Neo4jContainer<?> NEO4J =
            new Neo4jContainer<>(DockerImageName.parse("neo4j:5.26.32"))
                    .withoutAuthentication();
    private static Driver driver;
    private static DriverCypherExecutor cypher;
    private static volatile boolean shutdownHookInstalled;

    private RelixNeo4jTestSupport() {
    }

    public static synchronized Driver driver() {
        if (driver == null) {
            try {
                NEO4J.start();
                driver = GraphDatabase.driver(NEO4J.getBoltUrl(), AuthTokens.none());
                cypher = new DriverCypherExecutor(driver, "neo4j");
                installShutdownHook();
            } catch (RuntimeException failure) {
                if (driver != null) {
                    driver.close();
                    driver = null;
                }
                cypher = null;
                try {
                    if (NEO4J.isRunning()) {
                        NEO4J.stop();
                    }
                } catch (RuntimeException ignored) {
                    // Preserve the original startup failure for diagnostics.
                }
                throw failure;
            }
        }
        return driver;
    }

    public static synchronized DriverCypherExecutor cypher() {
        driver();
        return cypher;
    }

    /** Remove all graph data between sequential test classes without restarting Neo4j. */
    public static synchronized void reset() {
        cypher().write("MATCH (n) DETACH DELETE n", Map.of());
    }

    private static void installShutdownHook() {
        if (shutdownHookInstalled) {
            return;
        }
        shutdownHookInstalled = true;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (driver != null) {
                driver.close();
            }
            if (NEO4J.isRunning()) {
                NEO4J.stop();
            }
        }, "relix-neo4j-shutdown"));
    }
}
