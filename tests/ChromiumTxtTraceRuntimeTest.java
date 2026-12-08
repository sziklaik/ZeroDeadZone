import hu.sziklai.zerodeadzone.Entry;
import java.lang.reflect.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import android.content.Context;

public class ChromiumTxtTraceRuntimeTest {
    private static String read(Path f) throws Exception {
        return Files.exists(f) ? new String(Files.readAllBytes(f), StandardCharsets.UTF_8) : "";
    }
    private static String waitFor(Path f, String needle) throws Exception {
        String content = "";
        for (int i = 0; i < 120; i++) {
            Thread.sleep(20L);
            content = read(f);
            if (content.contains(needle)) return content;
        }
        throw new AssertionError("Missing " + needle + " in " + f + " content " + content.substring(0, Math.min(content.length(), 150)));
    }
    public static void main(String[] args) throws Exception {
        Path dir = Paths.get("/mnt/data/zdz4/external-files");
        Files.createDirectories(dir);
        Path current = dir.resolve("ZeroDeadZone-chromium-trace.txt");
        Path previous = dir.resolve("ZeroDeadZone-chromium-trace-previous.txt");
        Files.deleteIfExists(current);
        Files.deleteIfExists(previous);
        Class<?> c = Entry.class;
        Field fc = c.getDeclaredField("traceContext"); fc.setAccessible(true);
        fc.set(null, new Context());
        Field pkg = c.getDeclaredField("tracePackage"); pkg.setAccessible(true);
        pkg.set(null, "test.browser.debug");
        Field proc = c.getDeclaredField("traceProcess"); proc.setAccessible(true);
        proc.set(null, "test.browser.debug");
        Method browserTrace = c.getDeclaredMethod("browserTrace", String.class); browserTrace.setAccessible(true);
        browserTrace.invoke(null, "DOWN g=1 radius=18.0");
        browserTrace.invoke(null, "BEFORE g=1 action=2 move=1 native=false editor=false");
        browserTrace.invoke(null, "WHEEL g=1 n=1 accepted=false");
        String content = waitFor(current, "WHEEL g=1 n=1 accepted=false");
        if (!content.contains("package=test.browser.debug") || !content.contains("DOWN g=1")
                || !content.contains("BEFORE g=1") || content.contains("\\n")) {
            throw new AssertionError("Invalid Chromium TXT:\n" + content);
        }
        byte[] fill = new byte[5*1024*1024 + 100];
        Files.write(current, fill, StandardOpenOption.APPEND);
        browserTrace.invoke(null, "ROTATED segment 2");
        String currentText = waitFor(current, "ROTATED segment 2");
        if (!Files.exists(previous) || Files.size(previous) < 5*1024*1024
                || !currentText.contains("ZeroDeadZone 1.0 Chromium rolling diagnostic")) {
            throw new AssertionError("Rolling rotation failed");
        }
        browserTrace.invoke(null, "TAP g=2 after rotation");
        waitFor(current, "TAP g=2 after rotation");
        System.out.println("PASS: Chromium TXT created in app storage, proper line breaks, contains event state, and rotates at 5 MiB");
    }
}
