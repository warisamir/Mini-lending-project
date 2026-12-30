package com.waris.lending.loan.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.DeflaterOutputStream;

import com.waris.lending.platform.web.DomainException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.Test;

class PdfReaderTest {

    private final PdfReader reader = new PdfReader();

    @Test
    void readsEachPageAndFindsScans() {
        assertThat(reader.read(Pdf.of("Opening Balance 100.00", "", "Closing Balance 80.00")))
                .containsExactly("Opening Balance 100.00", "", "Closing Balance 80.00");
    }

    @Test
    void refusesWhatItCannotOpen() throws IOException {
        refused("%PDF-1.7 nonsense".getBytes(StandardCharsets.US_ASCII), "cannot be opened");
        refused(Pdf.of(new String[PdfText.MAX_PAGES + 1]), "more than 60 pages");
        try (var document = new PDDocument(); var out = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.protect(new StandardProtectionPolicy("owner", "user", new AccessPermission()));
            document.save(out);
            refused(out.toByteArray(), "without a password");
        }
    }

    /** A small file that unpacks to 300 MB. Only the separate process runs out of memory. */
    @Test
    void aFileMadeToUseUpMemoryIsRefused() throws IOException {
        var packed = new ByteArrayOutputStream();
        try (var out = new DeflaterOutputStream(packed)) {
            byte[] spaces = " ".repeat(1 << 20).getBytes(StandardCharsets.US_ASCII);
            for (int i = 0; i < 300; i++) {
                out.write(spaces);
            }
        }
        var file = new ByteArrayOutputStream();
        file.write(("%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n"
                + "2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n"
                + "3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]/Contents 4 0 R>>endobj\n4 0 obj<</Filter/FlateDecode"
                + "/Length " + packed.size() + ">>stream\n").getBytes(StandardCharsets.US_ASCII));
        file.write(packed.toByteArray());
        file.write("\nendstream endobj\ntrailer<</Root 1 0 R>>\n%%EOF".getBytes(StandardCharsets.US_ASCII));
        long before = System.nanoTime();
        try {
            assertThat(reader.read(file.toByteArray())).isEqualTo(List.of(""));
        } catch (DomainException ex) {
            assertThat(ex).hasMessageContaining("cannot be opened");
        }
        assertThat((System.nanoTime() - before) / 1_000_000_000).isLessThan(20);
    }

    private void refused(byte[] file, String message) {
        assertThatThrownBy(() -> reader.read(file)).hasMessageContaining(message);
    }

}
