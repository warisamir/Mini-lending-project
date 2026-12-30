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
