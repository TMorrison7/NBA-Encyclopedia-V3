package com.nbaencyclopedia.identity.outbox;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

import com.nbaencyclopedia.identity.events.IdentityEvents;

/** Each service declares the topics it owns; Spring creates them on startup if missing. */
@Configuration(proxyBeanMethods = false)
class KafkaTopicsConfig {

    @Bean
    NewTopic identityEventsTopic() {
        return TopicBuilder.name(IdentityEvents.TOPIC).partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic identityEventsDeadLetterTopic() {
        return TopicBuilder.name(IdentityEvents.TOPIC + ".DLT").partitions(3).replicas(1).build();
    }
}
