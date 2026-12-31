package com.waris.lending.loan.document;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.waris.lending.platform.web.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Applicants upload documents. Analysts read them and may let the document agent read them. */
@RestController
@RequestMapping("/api/v1/applications/{applicationId}/documents")
@RequiredArgsConstructor
class DocumentController {

    private final DocumentService service;

    record ReadingView(List<DocumentField> fields, List<FieldName> missing, List<String> warnings) {

        static ReadingView of(DocumentReading reading) {
            return new ReadingView(reading.fields(), reading.missing(), reading.warnings());
        }

    }

    /** Only staff see {@code reading}. It is null until the agent has read the document. */
    record DocumentView(UUID id, DocumentKind kind, int sizeBytes, int pages, boolean hasText, Instant uploadedAt,
            ReadingView reading) {

        static DocumentView of(DocumentStore.Row row, ReadingView reading) {
            return new DocumentView(row.id(), row.kind(), row.sizeBytes(), row.pageCount(), row.hasText(),
                    row.uploadedAt(), reading);
        }

    }

    enum Status {
        READ,
        /** The AI gave no usable answer, so a person reads the document. */
        MANUAL
    }

    record AnalysisView(Status status, String reason, ReadingView reading) {
    }

    /** The file name is not kept: it can hold personal data. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    DocumentView upload(@AuthenticationPrincipal Jwt token, @PathVariable UUID applicationId,
            @RequestParam DocumentKind kind, @RequestParam MultipartFile file) throws IOException {
        return DocumentView.of(service.upload(Actor.from(token), applicationId, kind, file.getBytes()), null);
    }

    @GetMapping
    List<DocumentView> list(@AuthenticationPrincipal Jwt token, @PathVariable UUID applicationId) {
        Actor actor = Actor.from(token);
        return service.list(actor, applicationId).stream().map(row -> DocumentView.of(row,
                actor.isStaff() ? service.reading(row).map(ReadingView::of).orElse(null) : null)).toList();
    }

    /** Sent as a download, so a browser never opens an untrusted file on our own address. */
    @GetMapping("/{id}/content")
    ResponseEntity<byte[]> open(@AuthenticationPrincipal Jwt token, @PathVariable UUID applicationId,
            @PathVariable UUID id) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + id + ".pdf\"")
                .body(service.open(Actor.from(token), applicationId, id));
    }

    @PostMapping("/{id}/analysis")
    AnalysisView analyse(@AuthenticationPrincipal Jwt token, @PathVariable UUID applicationId,
            @PathVariable UUID id) {
        var analysis = service.analyse(Actor.from(token), applicationId, id);
        return analysis.reading() == null ? new AnalysisView(Status.MANUAL, analysis.manualReason(), null)
                : new AnalysisView(Status.READ, null, ReadingView.of(analysis.reading()));
    }

}
