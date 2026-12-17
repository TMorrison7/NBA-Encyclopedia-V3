package com.nbaencyclopedia.review.cases;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.nbaencyclopedia.review.events.IncomingPayloads;
import com.nbaencyclopedia.review.events.IncomingPayloads.RecordSubmitted;
import com.nbaencyclopedia.review.events.IncomingPayloads.RoleChanged;
import com.nbaencyclopedia.review.outbox.IncomingEvents;
import com.nbaencyclopedia.review.outbox.IncomingEvents.Envelope;

/**
 * What review hears from other services: submissions that need a case, and who is an admin.
 * Each event is one transaction, marked in processed_event, so a redelivery is a no-op
 * (a submission never gets two cases).
 */
@Component
class IntakeListener {

    private static final Logger log = LoggerFactory.getLogger(IntakeListener.class);

    private final ReviewEngine engine;
    private final IncomingEvents incoming;

    IntakeListener(ReviewEngine engine, IncomingEvents incoming) {
        this.engine = engine;
        this.incoming = incoming;
    }

    @KafkaListener(topics = IncomingPayloads.RECORD_TOPIC)
    @Transactional
    void onRecordEvent(String message) {
        Envelope event = incoming.parse(message);
        if (!"RecordSubmitted".equals(event.eventType()) || !incoming.firstTime(event.eventId(), "review.record-events")) {
            return;
        }
        RecordSubmitted submitted = incoming.payload(event, RecordSubmitted.class);
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("versionId", submitted.versionId());
        context.put("title", submitted.title());
        context.put("type", submitted.type());
        context.put("keepPreviousVisible", submitted.keepPreviousVisible());
        CaseType type = submitted.isEdit() ? CaseType.RECORD_EDIT : CaseType.RECORD_NEW;
        engine.open(type, submitted.recordId(), submitted.authorId(), context, event.correlationId(), event.eventId());
        log.info("Opened {} case for record {}", type, submitted.recordId());
    }

    @KafkaListener(topics = IncomingPayloads.IDENTITY_TOPIC)
    @Transactional
    void onIdentityEvent(String message) {
        Envelope event = incoming.parse(message);
        boolean granted = "RoleGranted".equals(event.eventType());
        boolean revoked = "RoleRevoked".equals(event.eventType());
        if (!(granted || revoked) || !incoming.firstTime(event.eventId(), "review.identity-events")) {
            return;
        }
        RoleChanged change = incoming.payload(event, RoleChanged.class);
        if ("ADMIN".equals(change.role())) {
            engine.adminRoleChanged(change.userId(), granted);
        }
    }
}
