package com.nbaencyclopedia.review.outbox;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import com.nbaencyclopedia.review.events.ReviewEvents;

@Configuration(proxyBeanMethods = false)
class KafkaConfig {

    /** Each service declares only the topics it owns. */
    @Bean
    NewTopic reviewEventsTopic() {
        return TopicBuilder.name(ReviewEvents.TOPIC).partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic reviewEventsDeadLetterTopic() {
        return TopicBuilder.name(ReviewEvents.TOPIC + ".DLT").partitions(3).replicas(1).build();
    }

    /**
     * When a listener throws, retry 3 times one second apart. If it still fails, park the
     * event on <topic>.DLT (same partition) and move on, so one bad event can't block
     * every event behind it. The DLT is where an alert and a human take over.
     */
    @Bean
    CommonErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> template) {
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (record, exception) -> new TopicPartition(record.topic() + ".DLT", record.partition()));
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 3));
    }
}
