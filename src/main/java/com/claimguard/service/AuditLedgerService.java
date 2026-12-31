package com.claimguard.service;

import com.claimguard.domain.AuditEvent;
import com.claimguard.domain.AuditVerificationResult;
import com.claimguard.persistence.entity.AuditEventEntity;
import com.claimguard.persistence.mapper.AuditEventMapper;
import com.claimguard.support.JsonSupport;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class AuditLedgerService {

    private final AuditEventMapper auditEventMapper;

    public AuditLedgerService(AuditEventMapper auditEventMapper) {
        this.auditEventMapper = auditEventMapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEvent append(
            String claimId,
            String eventType,
            String actor,
            Map<String, Object> payload
    ) {
        LocalDateTime createdAt = JsonSupport.nowUtcMicros();
        return append(claimId, eventType, actor, payload, createdAt);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEvent append(
            String claimId,
            String eventType,
            String actor,
            Map<String, Object> payload,
            LocalDateTime createdAt
    ) {
        LocalDateTime timestamp = createdAt.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        AuditEventEntity last = auditEventMapper.selectLast(claimId);
        int seq = last == null ? 1 : last.getSeq() + 1;
        String previousHash = last == null ? JsonSupport.GENESIS_HASH : last.getEventHash();
        Map<String, Object> safePayload = payload == null ? Map.of() : payload;
        String payloadText = JsonSupport.canonicalJson(safePayload);
        String currentHash = eventHash(
                claimId,
                seq,
                eventType,
                actor,
                JsonSupport.formatTime(timestamp),
                previousHash,
                payloadText
        );
        AuditEventEntity entity = AuditEventEntity.builder()
                .claimId(claimId)
                .seq(seq)
                .eventType(eventType)
                .actor(actor)
                .payload(payloadText)
                .createdAt(timestamp)
                .prevHash(previousHash)
                .eventHash(currentHash)
                .build();
        auditEventMapper.insert(entity);
        return new AuditEvent(
                claimId,
                seq,
                eventType,
                actor,
                safePayload,
                timestamp,
                previousHash,
                currentHash
        );
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> events(String claimId) {
        return auditEventMapper.selectByClaimOrderBySeq(claimId).stream()
                .map(this::toDomain)
                .toList();
    }

    @Transactional(readOnly = true)
    public AuditVerificationResult verify(String claimId) {
        List<AuditEventEntity> entities = auditEventMapper.selectByClaimOrderBySeq(claimId);
        List<String> errors = new ArrayList<>();
        if (entities.isEmpty()) {
            errors.add("audit ledger is empty for this claim");
        }
        String previousHash = JsonSupport.GENESIS_HASH;
        int expectedSeq = 1;
        for (AuditEventEntity entity : entities) {
            if (entity.getSeq() == null || entity.getSeq() != expectedSeq) {
                errors.add("event sequence gap: expected " + expectedSeq + ", got " + entity.getSeq());
            }
            if (!previousHash.equals(entity.getPrevHash())) {
                errors.add("event " + entity.getSeq() + ": prev_hash mismatch");
            }
            String computed = eventHash(
                    entity.getClaimId(),
                    entity.getSeq(),
                    entity.getEventType(),
                    entity.getActor(),
                    JsonSupport.formatTime(entity.getCreatedAt()),
                    entity.getPrevHash(),
                    entity.getPayload()
            );
            if (!computed.equals(entity.getEventHash())) {
                errors.add("event " + entity.getSeq() + ": event_hash mismatch");
            }
            previousHash = entity.getEventHash();
            expectedSeq++;
        }
        return new AuditVerificationResult(claimId, errors.isEmpty(), entities.size(), errors);
    }

    private AuditEvent toDomain(AuditEventEntity entity) {
        return new AuditEvent(
                entity.getClaimId(),
                entity.getSeq(),
                entity.getEventType(),
                entity.getActor(),
                JsonSupport.parseMap(entity.getPayload()),
                entity.getCreatedAt(),
                entity.getPrevHash(),
                entity.getEventHash()
        );
    }

    private static String eventHash(
            String claimId,
            int seq,
            String eventType,
            String actor,
            String createdAt,
            String prevHash,
            String payloadText
    ) {
        String material = String.join(
                "\n",
                claimId,
                String.valueOf(seq),
                eventType,
                actor,
                createdAt,
                prevHash,
                payloadText
        );
        return JsonSupport.sha256(material);
    }
}
