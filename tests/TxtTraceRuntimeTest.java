import hu.sziklai.zerodeadzone.Entry;
import java.lang.reflect.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import android.content.Context;

public class TxtTraceRuntimeTest {
    public static void main(String[] args) throws Exception {
        Class<?> c = Entry.class;
        Field fc = c.getDeclaredField("traceContext"); fc.setAccessible(true);
        fc.set(null, new Context());
        Field pkg = c.getDeclaredField("tracePackage"); pkg.setAccessible(true);
        pkg.set(null, "test.debug.scroll");
        Method trace = c.getDeclaredMethod("trace", String.class); trace.setAccessible(true);
        trace.invoke(null, "ACT DOWN dx=0 dy=0");
        trace.invoke(null, "ACT MOVE dx=1.25 dy=0.5");
        Path p = Paths.get("/mnt/data/zdz4/external-files/ZeroDeadZone-trace.txt");
        String s = "";
        for (int i=0; i<40; i++) {
            Thread.sleep(50L);
            if (Files.exists(p)) {
                s = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                if (s.contains("ACT MOVE dx=1.25")) break;
            }
        }
        if (!s.contains("package=test.debug.scroll") || !s.contains("ACT MOVE dx=1.25")
                || s.contains("\\n") || s.split("\n").length < 6) {
            throw new AssertionError("invalid multi-line TXT: " + s);
        }
        System.out.println("PASS TXT trace actual newlines, app-owned path, async writer");
    }
}
