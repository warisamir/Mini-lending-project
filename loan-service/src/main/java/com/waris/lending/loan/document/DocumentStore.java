package com.waris.lending.loan.document;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Only adds and reads: nothing here can be changed or removed. */
@Repository
@RequiredArgsConstructor
class DocumentStore {

    /** {@code fields} is the newest reading as JSON, or null if the document has not been read. */
    record Row(UUID id, DocumentKind kind, int sizeBytes, int pageCount, boolean hasText, Instant uploadedAt,
            String fields) {
    }

    record Reuse(Fingerprint.Kind kind, UUID applicationId) {
    }

    record Sealed(byte[] bytes, String keyId) {
    }

    private static final String ROW = """
            SELECT d.id, d.kind, d.size_bytes, d.page_count, d.has_text, d.uploaded_at, r.fields
            FROM loan_document d LEFT JOIN LATERAL
                (SELECT fields FROM document_reading WHERE document_id = d.id ORDER BY id DESC LIMIT 1) r ON true
            WHERE d.application_id = ?
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Clock clock;

    /** False if the application already has this file. */
    boolean add(UUID id, UUID applicationId, DocumentKind kind, String sha256, int size, int pages, boolean hasText,
            String keyId, byte[] content, byte[] pageText, String uploadedBy) {
        return jdbc.sql("""
                INSERT INTO loan_document (id, application_id, kind, sha256, size_bytes, page_count, has_text, key_id,
                    content, page_text, uploaded_by, uploaded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (application_id, sha256) DO NOTHING""")
                .params(id, applicationId, kind.name(), sha256, size, pages, hasText, keyId, content, pageText,
                        uploadedBy, now())
                .update() == 1;
    }

    void addFingerprints(UUID documentId, List<Fingerprint> fingerprints) {
        for (Fingerprint one : fingerprints) {
            jdbc.sql("INSERT INTO document_fingerprint (document_id, kind, value) VALUES (?, ?, ?)")
                    .params(documentId, one.kind().name(), one.value()).update();
        }
    }

    /** Drafts are left out: staff may not know about them. They count once they are submitted. */
    List<Reuse> reused(UUID applicationId) {
        return jdbc.sql("""
                SELECT DISTINCT theirs.kind, other.id AS application_id
                FROM loan_application own
                JOIN loan_document document ON document.application_id = own.id
                JOIN document_fingerprint mine ON mine.document_id = document.id
                JOIN document_fingerprint theirs ON theirs.value = mine.value AND theirs.kind = mine.kind
                JOIN loan_document found ON found.id = theirs.document_id
                JOIN loan_application other ON other.id = found.application_id
                WHERE own.id = ? AND other.applicant_id <> own.applicant_id AND other.status <> 'DRAFT'
                ORDER BY theirs.kind, other.id""").param(applicationId).query(Reuse.class).list();
    }

    /** Newest first. */
    List<Row> list(UUID applicationId) {
        return jdbc.sql(ROW + "ORDER BY d.uploaded_at DESC, d.id").param(applicationId).query(Row.class).list();
    }

    Optional<Row> find(UUID applicationId, UUID id) {
        return jdbc.sql(ROW + "AND d.id = ?").params(applicationId, id).query(Row.class).optional();
    }

    Sealed content(UUID id) {
        return sealed("content", id);
    }

    Sealed pageText(UUID id) {
        return sealed("page_text", id);
    }

    void addReading(UUID documentId, long runId, List<DocumentField> fields, String requestedBy) {
        jdbc.sql("""
                INSERT INTO document_reading (document_id, agent_run_id, fields, requested_by, created_at)
                VALUES (?, ?, ?, ?, ?)""")
                .params(documentId, runId, json.writeValueAsString(fields), requestedBy, now()).update();
    }

    Optional<DocumentReading> reading(Row row) {
        return Optional.ofNullable(row.fields()).map(fields -> new DocumentReading(row.kind(),
                json.readValue(fields, new TypeReference<List<DocumentField>>() {
                })));
    }

    private Sealed sealed(String column, UUID id) {
        return jdbc.sql("SELECT " + column + ", key_id FROM loan_document WHERE id = ?").param(id)
                .query((row, number) -> new Sealed(row.getBytes(1), row.getString(2))).single();
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }

}
