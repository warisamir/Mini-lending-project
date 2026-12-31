package com.waris.lending.loan.document;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.waris.lending.loan.agent.AgentResult.Accepted;
import com.waris.lending.loan.agent.AgentResult.ManualReview;
import com.waris.lending.loan.agent.AgentRunner;
import com.waris.lending.loan.application.ApplicationStatus;
import com.waris.lending.loan.application.LoanApplication;
import com.waris.lending.loan.application.LoanApplicationService;
import com.waris.lending.loan.audit.AuditAction;
import com.waris.lending.loan.audit.AuditLog;
import com.waris.lending.loan.consent.ConsentLedger;
import com.waris.lending.loan.consent.ConsentPurpose;
import com.waris.lending.platform.web.Actor;
import com.waris.lending.platform.web.DomainException;
import com.waris.lending.platform.web.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Opening a file and asking a model are slow, so they happen outside database transactions. */
@Service
@RequiredArgsConstructor
public class DocumentService {

    private static final int MAX_DOCUMENTS = 20;
    private static final byte[] PDF = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final Set<ApplicationStatus> OPEN = EnumSet.of(ApplicationStatus.DRAFT, ApplicationStatus.SUBMITTED,
            ApplicationStatus.IN_REVIEW);

    private final LoanApplicationService applications;
    private final ConsentLedger consents;
    private final DocumentStore store;
    private final DocumentCipher cipher;
    private final PdfReader pdf;
    private final DocumentAgent agent;
    private final AgentRunner runner;
    private final AuditLog audit;
    private final TransactionTemplate transaction;
    private final JsonMapper json;

    /** A document as others see it. The reading is empty until the agent has read the document. */
    public record Uploaded(UUID id, DocumentKind kind, Optional<DocumentReading> reading) {
    }

    /** The text of a document. It can hold personal data, so it must not leave the service. */
    public record Original(DocumentKind kind, List<String> pages) {
    }

    /** Applications of other people that share something with this one. */
    public record Reused(List<UUID> file, List<UUID> transactions, List<UUID> pan) {
    }

    /** Either a reading, or the reason why a person must read the document. */
    record Analysis(DocumentReading reading, String manualReason) {
    }

    DocumentStore.Row upload(Actor actor, UUID applicationId, DocumentKind kind, byte[] file) {
        requireOpen(actor, applicationId);
        String keyId = cipher.keyId();
        // Also finds a file of another type before a process is started for it.
        if (file.length < PDF.length || !Arrays.equals(PDF, Arrays.copyOf(file, PDF.length))) {
            throw DomainException.unreadable("Only PDF files are accepted");
        }
        List<String> pages = pdf.read(file);
        UUID id = UUID.randomUUID();
        byte[] content = cipher.encrypt(file, id + "/content");
        byte[] text = cipher.encrypt(json.writeValueAsBytes(pages), id + "/text");
        String sha256 = sha256(file);
        List<Fingerprint> fingerprints = Fingerprint.of(kind, sha256, pages, cipher);
        boolean hasText = pages.stream().anyMatch(page -> !page.isBlank());
        return transaction.execute(status -> {
            LoanApplication application = requireOpen(actor, applicationId);
            if (store.list(applicationId).size() >= MAX_DOCUMENTS) {
                throw DomainException.conflict("An application can have at most " + MAX_DOCUMENTS + " documents");
            }
            if (!store.add(id, applicationId, kind, sha256, file.length, pages.size(), hasText, keyId, content,
                    text, actor.id())) {
                throw DomainException.conflict("This file is already uploaded");
            }
            store.addFingerprints(id, fingerprints);
            record(actor, application, AuditAction.DOCUMENT_UPLOADED);
            return find(applicationId, id);
        });
    }

    List<DocumentStore.Row> list(Actor actor, UUID applicationId) {
        applications.get(actor, applicationId);
        return store.list(applicationId);
    }

    byte[] open(Actor actor, UUID applicationId, UUID id) {
        LoanApplication application = applications.get(actor, applicationId);
        find(applicationId, id);
        var sealed = store.content(id);
        byte[] content = cipher.decrypt(sealed.bytes(), sealed.keyId(), id + "/content");
        transaction.executeWithoutResult(status -> record(actor, application, AuditAction.DOCUMENT_VIEWED));
        return content;
    }

    Analysis analyse(Actor actor, UUID applicationId, UUID id) {
        LoanApplication application = applications.getForStaff(actor, Role.ANALYST, applicationId);
        if (application.getStatus() != ApplicationStatus.IN_REVIEW) {
            throw DomainException.conflict("Documents are read during review only");
        }
        DocumentStore.Row row = find(applicationId, id);
        consents.requireActive(applicationId, EnumSet.of(ConsentPurpose.AI_DOCUMENT_ANALYSIS));
        if (!row.hasText()) {
            return new Analysis(null, "The document is a scan without readable text");
        }
        List<String> pages = pages(id);
        var result = runner.run(agent, agent.prepare(DocumentAgent.Input.of(row.kind(), pages)), applicationId);
        if (result instanceof ManualReview<DocumentAgent.Output> refused) {
            return new Analysis(null, refused.reason());
        }
        var accepted = (Accepted<DocumentAgent.Output>) result;
        List<DocumentField> fields = agent.read(accepted.output());
        transaction.executeWithoutResult(status -> {
            store.addReading(id, accepted.runId(), fields, actor.id());
            record(actor, application, AuditAction.DOCUMENT_READ_BY_AI);
        });
        return new Analysis(new DocumentReading(row.kind(), fields), null);
    }

    /** For other parts of loan-service, which check access themselves. Newest first. */
    public List<Uploaded> documents(UUID applicationId) {
        return store.list(applicationId).stream()
                .map(row -> new Uploaded(row.id(), row.kind(), store.reading(row))).toList();
    }

    /** For other parts of loan-service, which check access themselves. Newest first, without scans. */
    public List<Original> originals(UUID applicationId) {
        return store.list(applicationId).stream().filter(DocumentStore.Row::hasText)
                .map(row -> new Original(row.kind(), pages(row.id()))).toList();
    }

    public Reused reused(UUID applicationId) {
        List<DocumentStore.Reuse> all = store.reused(applicationId);
        return new Reused(of(Fingerprint.Kind.FILE, all), of(Fingerprint.Kind.TRANSACTIONS, all),
                of(Fingerprint.Kind.PAN, all));
    }

    private static List<UUID> of(Fingerprint.Kind kind, List<DocumentStore.Reuse> all) {
        return all.stream().filter(one -> one.kind() == kind).map(DocumentStore.Reuse::applicationId).toList();
    }

    private List<String> pages(UUID id) {
        var sealed = store.pageText(id);
        return json.readValue(cipher.decrypt(sealed.bytes(), sealed.keyId(), id + "/text"),
                new TypeReference<List<String>>() {
                });
    }

    Optional<DocumentReading> reading(DocumentStore.Row row) {
        return store.reading(row);
    }

    private LoanApplication requireOpen(Actor actor, UUID applicationId) {
        LoanApplication application = applications.getOwn(actor, applicationId);
        if (!OPEN.contains(application.getStatus())) {
            throw DomainException.conflict("Documents cannot be added to an application that is "
                    + application.getStatus());
        }
        consents.requireActive(applicationId, EnumSet.of(ConsentPurpose.APPLICATION_PROCESSING));
        return application;
    }

    private DocumentStore.Row find(UUID applicationId, UUID id) {
        return store.find(applicationId, id).orElseThrow(() -> DomainException.notFound("Document not found"));
    }

    private void record(Actor actor, LoanApplication application, AuditAction action) {
        audit.record(application.getId(), actor, action, application.getStatus(), application.getStatus());
    }

    private static String sha256(byte[] file) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

}
