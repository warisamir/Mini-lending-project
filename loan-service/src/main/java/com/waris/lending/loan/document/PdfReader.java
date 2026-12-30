package com.waris.lending.loan.document;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import com.waris.lending.platform.web.DomainException;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

/**
 * Opens an untrusted PDF in a separate Java process with little memory, a time limit and an empty environment. A file
 * made to use up memory or time cannot take the service with it, and the process is not handed any passwords.
 */
@Component
class PdfReader {

    private static final int SECONDS = 15;
    private static final int AT_ONCE = 2;
    private static final String JAR_LAUNCHER = "org.springframework.boot.loader.launch.PropertiesLauncher";

    private final Semaphore slots = new Semaphore(AT_ONCE);

    /** The text of each page. A scanned page is empty. */
    List<String> read(byte[] pdf) {
        try {
            if (!slots.tryAcquire(SECONDS, TimeUnit.SECONDS)) {
                throw DomainException.unavailable("Too many documents at the moment. Try again shortly");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw DomainException.unavailable("The service is stopping");
        }
        try {
            return pages(run(pdf));
        } catch (IOException ex) {
            throw unreadable();
        } finally {
            slots.release();
        }
    }

    private static byte[] run(byte[] pdf) throws IOException {
        var builder = new ProcessBuilder(command()).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().clear();
        Process process = builder.start();
        try {
            CompletableFuture.delayedExecutor(SECONDS, TimeUnit.SECONDS).execute(process::destroyForcibly);
            try (OutputStream in = process.getOutputStream()) {
                in.write(pdf);
            }
            byte[] output = process.getInputStream().readAllBytes();
            int code = process.waitFor();
            if (code == PdfText.TOO_MANY_PAGES) {
                throw DomainException.unreadable("The file has more than " + PdfText.MAX_PAGES + " pages");
            }
            if (code != 0) {
                throw unreadable();
            }
            return output;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unreadable();
        } finally {
            process.destroyForcibly();
        }
    }

    private static List<String> command() {
        String main = PdfText.class.getName();
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx96m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-Djava.awt.headless=true",
                "-Duser.home=" + System.getProperty("java.io.tmpdir"), "-cp", System.getProperty("java.class.path")));
        // The packaged application keeps its libraries inside one jar, which only Spring Boot's launcher can open.
        if (ClassUtils.isPresent(JAR_LAUNCHER, null)) {
            command.add("-Dloader.main=" + main);
            command.add(JAR_LAUNCHER);
        } else {
            command.add(main);
        }
        return command;
    }

    private static List<String> pages(byte[] output) throws IOException {
        var in = new DataInputStream(new ByteArrayInputStream(output));
        int count = in.readInt();
        List<String> pages = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            pages.add(new String(in.readNBytes(in.readInt()), StandardCharsets.UTF_8));
        }
        return pages;
    }

    private static DomainException unreadable() {
        return DomainException.unreadable("The file cannot be opened. Upload a PDF without a password");
    }

}
