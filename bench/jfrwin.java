import java.nio.file.*; import java.time.*; import java.util.*; import jdk.jfr.consumer.*;
/** Profile of one thread in a time window: java jfrwin.java file.jfr HH:mm:ss HH:mm:ss [depth of chains] [thread] */
public class jfrwin {
    public static void main(String[] a) throws Exception {
        LocalTime from = LocalTime.parse(a[1]), to = LocalTime.parse(a[2]); int n = 0; String thread = a.length > 4 ? a[4] : "Server thread";
        Map<String, Integer> incl = new HashMap<>(), self = new HashMap<>(), sec = new TreeMap<>(), other = new HashMap<>(); double gc = 0;
        try (RecordingFile f = new RecordingFile(Path.of(a[0]))) { while (f.hasMoreEvents()) {
            RecordedEvent e = f.readEvent(); LocalTime t = LocalTime.ofInstant(e.getStartTime(), ZoneId.systemDefault());
            if (t.isBefore(from) || t.isAfter(to)) continue; String type = e.getEventType().getName();
            if (type.equals("jdk.GCPhasePause")) { gc += e.getDuration().toNanos() / 1e6; continue; }
            boolean park = type.equals("jdk.ThreadPark") || type.equals("jdk.JavaMonitorEnter") || type.equals("jdk.FileWrite") || type.equals("jdk.FileForce");
            if (park && e.getThread() != null && thread.equals(e.getThread().getJavaName())) { other.merge(type + " ms", (int) e.getDuration().toMillis(), Integer::sum); continue; }
            if (!type.equals("jdk.ExecutionSample") && !type.equals("jdk.NativeMethodSample")) continue;
            RecordedThread th = e.getThread("sampledThread"); if (th == null || !thread.equals(th.getJavaName()) || e.getStackTrace() == null) continue;
            n++; sec.merge(t.withNano(0).toString(), 1, Integer::sum); Set<String> seen = new HashSet<>(); boolean top = true;
            for (RecordedFrame fr : e.getStackTrace().getFrames()) { String c = fr.getMethod().getType().getName(); String m = c.substring(c.lastIndexOf('.') + 1) + "." + fr.getMethod().getName();
                if (top) { self.merge(m, 1, Integer::sum); top = false; } if (seen.add(m)) incl.merge(m + ":" + fr.getLineNumber(), 1, Integer::sum); }
        } }
        System.out.printf("samples %d, gc pauses %.0f ms, waits %s%nper second %s%n", n, gc, other, sec); print("self", self, n, 22); print("inclusive", incl, n, a.length > 3 ? Integer.parseInt(a[3]) : 50);
    }
    static void print(String w, Map<String, Integer> m, int n, int k) { System.out.println("== " + w); m.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(k).forEach(e -> System.out.printf("%6.2f%%  %s%n", 100.0 * e.getValue() / n, e.getKey())); }
}
