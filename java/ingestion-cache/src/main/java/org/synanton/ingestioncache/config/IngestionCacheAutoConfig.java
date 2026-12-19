package org.synanton.ingestioncache.config;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.CqlSessionBuilder;
import org.synanton.ingestioncache.activation.CassandraSourceActivationStore;
import org.synanton.ingestioncache.activation.SourceActivationStore;
import org.synanton.ingestioncache.cache.ExtractionCacheStore;
import org.synanton.ingestioncache.claim.PromotionOwnershipStore;
import org.synanton.ingestioncache.quarantine.QuarantineStore;
import org.synanton.ingestioncache.client.IngestionCacheClient;
import org.synanton.ingestioncache.compliance.ComplianceDeletionAuditStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.InetSocketAddress;

@Configuration
@EnableConfigurationProperties(IngestionCacheProperties.class)
public class IngestionCacheAutoConfig {

    @Bean
    @ConditionalOnMissingBean
    public CqlSession cqlSession(IngestionCacheProperties props) {
        CqlSessionBuilder builder = CqlSession.builder()
            .withLocalDatacenter(props.localDc());
        for (String cp : props.contactPoints()) {
            builder.addContactPoint(new InetSocketAddress(cp, props.port()));
        }
        CqlSession session = builder.build();
        SchemaInstaller.install(session);
        return session;
    }

    @Bean
    @ConditionalOnMissingBean
    public IngestionCacheClient ingestionCacheClient(CqlSession session) {
        return new IngestionCacheClient(session);
    }

    @Bean
    @ConditionalOnMissingBean
    public SourceActivationStore sourceActivationStore(CqlSession session) {
        return new CassandraSourceActivationStore(session);
    }

    @Bean
    @ConditionalOnMissingBean
    public PromotionOwnershipStore promotionOwnershipStore(CqlSession session) {
        return new PromotionOwnershipStore(session);
    }

    @Bean
    @ConditionalOnMissingBean
    public QuarantineStore quarantineStore(CqlSession session) {
        return new QuarantineStore(session);
    }

    @Bean
    @ConditionalOnMissingBean
    public ExtractionCacheStore extractionCacheStore(CqlSession session) {
        return new ExtractionCacheStore(session);
    }

    @Bean
    @ConditionalOnMissingBean
    public ComplianceDeletionAuditStore complianceDeletionAuditStore(CqlSession session) {
        return new ComplianceDeletionAuditStore(session);
    }
}
