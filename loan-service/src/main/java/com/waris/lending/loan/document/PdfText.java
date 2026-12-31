package com.waris.lending.loan.document;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/** Reads the text of a PDF. Runs in its own process, started by {@link PdfReader}, because the file is untrusted. */
final class PdfText {

    static final int TOO_MANY_PAGES = 3;
    static final int MAX_PAGES = 60;
    private static final int UNREADABLE = 2;
    private static final int MAX_PAGE_CHARACTERS = 20_000;

    private PdfText() {
    }

    /** PDF on standard input; on standard output the number of pages, then the length and text of each page. */
    public static void main(String[] args) {
        PrintStream result = System.out;
        // Libraries may log to standard output.
        System.setOut(System.err);
        try {
            int code = write(System.in.readAllBytes(), new DataOutputStream(result));
            result.flush();
            System.exit(code);
        } catch (Throwable ex) {
            Runtime.getRuntime().halt(UNREADABLE);
        }
    }

    private static int write(byte[] pdf, DataOutputStream out) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            int pages = document.getNumberOfPages();
            if (pages == 0) {
                return UNREADABLE;
            }
            if (pages > MAX_PAGES) {
                return TOO_MANY_PAGES;
            }
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            out.writeInt(pages);
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document).strip();
                byte[] bytes = text.substring(0, Math.min(text.length(), MAX_PAGE_CHARACTERS))
                        .getBytes(StandardCharsets.UTF_8);
                out.writeInt(bytes.length);
                out.write(bytes);
            }
            out.flush();
            return 0;
        }
    }

}
