package com.ravi.lenspulse.plugin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds every function in a Kotlin / Java source file and keeps a short excerpt of it, keyed
 * `Class.function` (innermost class; top-level Kotlin functions use `FileKt`). LensPulse shows these
 * excerpts on device as the "code glimpse" next to the function that ran.
 */
public final class SourceIndexer {

    public static final int MAX_LINES = 24;

    public static final class Snippet {
        public final String key;
        public final String file;
        public final int line;
        public final List<String> lines;

        Snippet(String key, String file, int line, List<String> lines) {
            this.key = key;
            this.file = file;
            this.line = line;
            this.lines = lines;
        }
    }

    private static final Pattern TYPE = Pattern.compile(
            "^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s+)*(?:(?:public|private|protected|internal|open|abstract|sealed|data|inner|"
                    + "enum|annotation|value|final|static|fun)\\s+)*(companion\\s+object|class|object|interface|record)\\b\\s*(\\w+)?");
    private static final Pattern KFUN = Pattern.compile(
            "^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s+)*(?:(?:public|private|protected|internal|open|override|abstract|final|"
                    + "suspend|inline|operator|infix|tailrec|external)\\s+)*fun\\s+(?:<[^>]*>\\s*)?(?:[\\w.<>?, ]+\\.)?(\\w+)\\s*\\(");
    private static final Pattern JMETHOD = Pattern.compile(
            "^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s+)*(?:(?:public|private|protected|static|final|synchronized|abstract|native|default)\\s+)*"
                    + "(?:<[^>]+>\\s+)?[\\w.$<>\\[\\],?]+(?:\\s*<[^>]*>)?\\s+(\\w+)\\s*\\(");
    private static final Set<String> NOT_METHODS = Set.of(
            "if", "for", "while", "switch", "catch", "return", "new", "else", "throw", "synchronized", "try", "do");

    private static final class Scope {
        final String name;
        final int depth;

        Scope(String name, int depth) {
            this.name = name;
            this.depth = depth;
        }
    }

    public static List<Snippet> index(String fileName, String source) {
        boolean kotlin = fileName.endsWith(".kt");
        String fileClass = fileName.replaceAll("\\.(kt|java)$", "") + (kotlin ? "Kt" : "");
        String[] lines = source.split("\r?\n", -1);
        List<Snippet> out = new ArrayList<>();
        Deque<Scope> scopes = new ArrayDeque<>();
        int depth = 0;
        String pendingType = null;
        boolean[] inBlockComment = {false};

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int[] braces = countBraces(line, inBlockComment);
            int before = depth;

            Matcher t = TYPE.matcher(line);
            if (t.find()) {
                String kind = t.group(1);
                pendingType = kind.startsWith("companion") ? (t.group(2) != null ? t.group(2) : "Companion") : t.group(2);
            }

            String fn = null;
            Matcher k = kotlin ? KFUN.matcher(line) : null;
            if (k != null && k.find()) {
                fn = k.group(1);
            } else if (!kotlin) {
                Matcher j = JMETHOD.matcher(line);
                int memberDepth = scopes.isEmpty() ? -1 : scopes.peek().depth;
                // A declaration opens a body (or wraps); a call statement ends with ';'.
                boolean declaration = line.contains("{") || !line.trim().endsWith(";");
                if (j.find() && declaration && before == memberDepth && !NOT_METHODS.contains(firstWord(line))) {
                    fn = j.group(1);
                }
            }
            if (fn != null) {
                String owner = scopes.isEmpty() ? fileClass : scopes.peek().name;
                out.add(new Snippet(owner + "." + fn, fileName, i + 1, excerpt(lines, i, before)));
            }

            if (braces[0] > 0 && pendingType != null) {
                scopes.push(new Scope(pendingType, before + 1));
                pendingType = null;
            }
            depth = Math.max(0, depth + braces[0] - braces[1]);
            while (!scopes.isEmpty() && scopes.peek().depth > depth) scopes.pop();
        }
        return out;
    }

    private static String firstWord(String line) {
        String s = line.trim();
        int i = 0;
        while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
        return s.substring(0, i);
    }

    /** From the declaration until its body closes (or a short expression body ends). */
    private static List<String> excerpt(String[] lines, int start, int depthBefore) {
        List<String> out = new ArrayList<>();
        int depth = depthBefore;
        boolean opened = false;
        boolean[] comment = {false};
        for (int i = start; i < lines.length && out.size() < MAX_LINES; i++) {
            String l = lines[i];
            out.add(l);
            int[] b = countBraces(l, comment);
            if (b[0] > 0) opened = true;
            depth += b[0] - b[1];
            if (opened && depth <= depthBefore) return trimIndent(out);
            if (!opened && i > start && (l.trim().isEmpty() || !continues(lines[i]))) return trimIndent(out);
            if (!opened && i == start && l.contains("=") && !continues(l)) return trimIndent(out);
        }
        if (out.size() >= MAX_LINES) out.add("    …");
        return trimIndent(out);
    }

    private static boolean continues(String l) {
        String s = l.trim();
        return s.endsWith("=") || s.endsWith("(") || s.endsWith(",") || s.endsWith(".") || s.endsWith("->")
                || s.endsWith("&&") || s.endsWith("||") || s.endsWith("+") || s.endsWith(":");
    }

    private static List<String> trimIndent(List<String> lines) {
        int min = Integer.MAX_VALUE;
        for (String l : lines) {
            if (l.trim().isEmpty()) continue;
            int n = 0;
            while (n < l.length() && (l.charAt(n) == ' ' || l.charAt(n) == '\t')) n++;
            min = Math.min(min, n);
        }
        if (min == Integer.MAX_VALUE) min = 0;
        List<String> out = new ArrayList<>();
        for (String l : lines) out.add(l.length() >= min ? l.substring(min).replace("\t", "    ") : l.trim());
        return out;
    }

    /** {opens, closes} ignoring strings, chars and comments. */
    static int[] countBraces(String line, boolean[] inBlockComment) {
        int open = 0;
        int close = 0;
        boolean inString = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            char next = i + 1 < line.length() ? line.charAt(i + 1) : 0;
            if (inBlockComment[0]) {
                if (c == '*' && next == '/') {
                    inBlockComment[0] = false;
                    i++;
                }
                continue;
            }
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    inString = false;
                }
                continue;
            }
            if (c == '/' && next == '/') break;
            if (c == '/' && next == '*') {
                inBlockComment[0] = true;
                i++;
                continue;
            }
            if (c == '"' || c == '\'') {
                inString = true;
                quote = c;
                continue;
            }
            if (c == '{') open++;
            if (c == '}') close++;
        }
        return new int[] {open, close};
    }

    /** `@@ key<TAB>file<TAB>line` then each code line prefixed with `|`. */
    public static void write(List<Snippet> snippets, StringBuilder sb) {
        for (Snippet s : snippets) {
            sb.append("@@ ").append(s.key).append('\t').append(s.file).append('\t').append(s.line).append('\n');
            for (String l : s.lines) sb.append('|').append(l).append('\n');
        }
    }
}
