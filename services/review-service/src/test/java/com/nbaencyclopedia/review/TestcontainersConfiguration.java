package com.nbaencyclopedia.review;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;

/** Real MySQL and Kafka in throwaway containers, shared by every test class that imports this. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mysql() {
        return new MySQLContainer("mysql:8.4").withDatabaseName("review_db");
    }

    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
        return new KafkaContainer("apache/kafka:4.3.1");
    }

    /** record- and identity-service own these topics; in tests nobody else creates them, so we do. */
    @Bean
    NewTopic recordEventsTopic() {
        return TopicBuilder.name("record.events.v1").partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic identityEventsTopic() {
        return TopicBuilder.name("identity.events.v1").partitions(3).replicas(1).build();
    }
}
