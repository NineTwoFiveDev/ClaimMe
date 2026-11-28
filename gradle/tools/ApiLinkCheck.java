import java.lang.classfile.*;
import java.lang.classfile.constantpool.*;
import java.lang.classfile.instruction.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.lang.reflect.AccessFlag;

/**
 * Checks that the compiled ClaimMe jars link against a newer server API.
 *
 * <p>ClaimMe is compiled against the oldest supported Paper API. A newer server can still break it at runtime
 * if a class or method it calls was removed, moved, made static, or turned from a class into an interface.
 * This reads every method call and field access in the jars and resolves it against the newer API, the way the
 * JVM would when the plugin loads. Run it through {@code ./gradlew checkLatestApi}; it needs Java 25 or newer.
 *
 * <p>Usage: {@code java ApiLinkCheck.java <api classpath> <jar>...}
 */
public class ApiLinkCheck {
    record Info(boolean iface, String sup, List<String> ifs, Map<String,Integer> methods, Map<String,Integer> fields) {}
    static Map<String,byte[]> api = new HashMap<>();
    static Map<String,Info> cache = new HashMap<>();

    static byte[] bytes(String n) throws Exception {
        if (api.containsKey(n)) return api.get(n);
        try (var s = ClassLoader.getSystemResourceAsStream(n + ".class")) { return s == null ? null : s.readAllBytes(); }
    }
    static Info info(String n) throws Exception {
        if (cache.containsKey(n)) return cache.get(n);
        byte[] b = bytes(n); Info i = null;
        if (b != null) {
            ClassModel m = ClassFile.of().parse(b);
            Map<String,Integer> ms = new HashMap<>(), fs = new HashMap<>();
            for (var mm : m.methods()) ms.put(mm.methodName().stringValue()+mm.methodType().stringValue(), mm.flags().flagsMask());
            for (var f : m.fields()) fs.put(f.fieldName().stringValue()+":"+f.fieldType().stringValue(), f.flags().flagsMask());
            i = new Info(m.flags().has(AccessFlag.INTERFACE), m.superclass().map(c->c.asInternalName()).orElse(null),
                m.interfaces().stream().map(c->c.asInternalName()).toList(), ms, fs);
        }
        cache.put(n, i); return i;
    }
    static Integer find(String owner, String key, boolean method, Set<String> seen) throws Exception {
        if (owner == null || !seen.add(owner)) return null;
        Info i = info(owner); if (i == null) return null;
        Integer f = method ? i.methods.get(key) : i.fields.get(key);
        if (f != null) return f;
        if (method && key.startsWith("clone()") ) return 1;
        Integer r = find(i.sup, key, method, seen); if (r != null) return r;
        for (String s : i.ifs) { r = find(s, key, method, seen); if (r != null) return r; }
        if (method && i.iface) return find("java/lang/Object", key, true, seen);
        return null;
    }
    static boolean watched(String o) { return o.startsWith("org/bukkit/") || o.startsWith("io/papermc/") || o.startsWith("net/kyori/") || o.startsWith("com/destroystokens/") || o.startsWith("org/spigotmc/") || o.startsWith("net/md_5/") || o.startsWith("org/joml/") || o.startsWith("com/google/") || o.startsWith("org/slf4j/") || o.startsWith("org/jetbrains/"); }

    public static void main(String[] a) throws Exception {
        for (String entry : a[0].split(java.io.File.pathSeparator)) {
            Path p = Path.of(entry);
            if (!entry.endsWith(".jar") || !Files.isRegularFile(p)) continue;
            try (var j = new JarFile(p.toFile())) {
            for (var e : Collections.list(j.entries())) if (e.getName().endsWith(".class") && !e.getName().startsWith("META-INF"))
                api.putIfAbsent(e.getName().replace(".class",""), j.getInputStream(e).readAllBytes());
            }
        }
        Set<String> problems = new TreeSet<>();
        for (int k = 1; k < a.length; k++) try (var j = new JarFile(a[k])) {
            for (var e : Collections.list(j.entries())) {
                if (!e.getName().endsWith(".class") || e.getName().startsWith("META-INF")) continue;
                ClassModel cm = ClassFile.of().parse(j.getInputStream(e).readAllBytes());
                String me = cm.thisClass().asInternalName();
                if (me.startsWith("dev/ninetwofive/claimme/libs/")) continue;
                for (var ce : cm.constantPool()) if (ce instanceof ClassEntry c) {
                    String n = c.asInternalName(); while (n.startsWith("[")) n = n.substring(1);
                    if (n.startsWith("L")) n = n.substring(1, n.length()-1);
                    if (n.length()>1 && watched(n) && info(n) == null) problems.add("MISSING CLASS " + n + " (used by " + me + ")");
                }
                for (var mm : cm.methods()) mm.code().ifPresent(code -> { for (var el : code) try {
                    if (el instanceof InvokeInstruction ii) {
                        String o = ii.owner().asInternalName(); if (!watched(o)) continue;
                        String key = ii.name().stringValue()+ii.type().stringValue();
                        Info oi = info(o); if (oi == null) continue;
                        Integer f = find(o, key, true, new HashSet<>());
                        String where = " in " + me + "." + mm.methodName().stringValue();
                        if (f == null) { problems.add("MISSING METHOD " + o + "." + key + where); continue; }
                        boolean st = (f & 0x8) != 0;
                        switch (ii.opcode()) {
                            case INVOKESTATIC -> { if (!st) problems.add("NOW INSTANCE " + o+"."+key+where); }
                            case INVOKEINTERFACE -> { if (!oi.iface) problems.add("NOW CLASS (was interface) " + o+"."+key+where); if (st) problems.add("NOW STATIC "+o+"."+key+where);}
                            case INVOKEVIRTUAL -> { if (oi.iface) problems.add("NOW INTERFACE (was class) " + o+"."+key+where); if (st) problems.add("NOW STATIC "+o+"."+key+where);}
                            default -> {}
                        }
                        if (ii.isInterface() != oi.iface && ii.opcode()==Opcode.INVOKESTATIC) problems.add("INTERFACE FLAG MISMATCH " + o+"."+key+where);
                    } else if (el instanceof FieldInstruction fi) {
                        String o = fi.owner().asInternalName(); if (!watched(o) || info(o)==null) continue;
                        Integer f = find(o, fi.name().stringValue()+":"+fi.type().stringValue(), false, new HashSet<>());
                        if (f == null) problems.add("MISSING FIELD " + o + "." + fi.name().stringValue()+":"+fi.type().stringValue()+" in "+me);
                    }
                } catch (Exception x) { throw new RuntimeException(x);} });
            }
        }
        problems.forEach(System.out::println);
        if (!problems.isEmpty()) {
            System.out.println(problems.size() + " calls would fail on the newer server API.");
            System.exit(1);
        }
        System.out.println("All server API calls link against the newer API.");
    }
}
