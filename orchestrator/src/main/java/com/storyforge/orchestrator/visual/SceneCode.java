package com.storyforge.orchestrator.visual;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The safety check on a scene Claude wrote, before it is bundled or rendered. The code runs in the renderer's
 * browser, and the prompt that produced it contains text from the web (inspiration transcripts), so a scene may only
 * draw: React, Remotion and the channel's design kit, nothing that reaches the network, the page around it, the
 * file system or another module, and nothing random (every render must be identical).
 */
public final class SceneCode {

    public static final int MAX_CHARS = 16_000;
    static final Set<String> IMPORTS = Set.of("react", "remotion", "@kit");

    private static final Pattern IMPORT = Pattern.compile("(?m)^\\s*import\\s+(?:[^'\";]*?\\s+from\\s+)?['\"]([^'\"]+)['\"]");
    private static final Pattern REQUIRE = Pattern.compile("\\brequire\\s*\\(|\\bimport\\s*\\(");
    private static final Pattern EXPORT_DEFAULT = Pattern.compile("\\bexport\\s+default\\b");
    /** What a scene never needs: each entry is a pattern and the reason given back to Claude. */
    private static final List<Rule> FORBIDDEN = List.of(
            new Rule("\\bfetch\\s*\\(|XMLHttpRequest|WebSocket|EventSource|sendBeacon", "no network access"),
            new Rule("\\beval\\s*\\(|\\bnew\\s+Function\\b|\\bFunction\\s*\\(", "no eval or Function"),
            new Rule("\\b(?:window|document|globalThis)\\b"
                    + "|\\b(?:top|parent|self|opener)\\s*\\.\\s*(?:location|postMessage|fetch|document|open|close)\\b",
                    "no window, document or globalThis"),
            new Rule("\\b(?:localStorage|sessionStorage|indexedDB|navigator|location|process|Worker)\\b",
                    "no storage, navigator, location, process or workers"),
            new Rule("(?i)\\bhttps?:|\\bdata:|//[a-z0-9.-]+\\.[a-z]{2,}/", "no URLs or data: links: draw everything"),
            new Rule("dangerouslySetInnerHTML|innerHTML|outerHTML", "no raw HTML"),
            new Rule("\\bMath\\.random\\b|\\bDate\\.now\\b|\\bnew\\s+Date\\b|performance\\.now",
                    "deterministic only: use remotion's random(seed) and the frame"),
            new Rule("\\b(?:setTimeout|setInterval|requestAnimationFrame)\\b",
                    "no timers: everything follows useCurrentFrame()"),
            new Rule("\\b(?:Img|Video|OffthreadVideo|Audio|IFrame|staticFile)\\b|<\\s*(?:img|video|audio|iframe|script|link|object|embed)\\b",
                    "no media files, iframes or scripts: draw with SVG and CSS"));

    private record Rule(Pattern pattern, String reason) {
        Rule(String regex, String reason) {
            this(Pattern.compile(regex), reason);
        }
    }

    private SceneCode() {
    }

    /** What is wrong with the code, empty when it may be rendered. */
    public static List<String> problems(String code) {
        List<String> problems = new ArrayList<>();
        if (code == null || code.isBlank()) {
            return List.of("no code");
        }
        if (code.length() > MAX_CHARS) {
            problems.add("longer than " + MAX_CHARS + " characters");
        }
        if (!EXPORT_DEFAULT.matcher(code).find()) {
            problems.add("no default export (export default function Scene...)");
        }
        Matcher imports = IMPORT.matcher(code);
        while (imports.find()) {
            if (!IMPORTS.contains(imports.group(1))) {
                problems.add("imports '" + imports.group(1) + "': only react, remotion and @kit");
            }
        }
        if (REQUIRE.matcher(code).find()) {
            problems.add("no require() or dynamic import()");
        }
        String body = withoutStrings(code);
        for (Rule rule : FORBIDDEN) {
            if (rule.pattern().matcher(rule.reason().startsWith("no URLs") ? code : body).find()) {
                problems.add(rule.reason());
            }
        }
        return problems;
    }

    /** The code with comments removed and string contents blanked, so on-screen words cannot trip the rules. */
    static String withoutStrings(String code) {
        String noComments = code.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//[^\\n]*", " ");
        return noComments.replaceAll("'(?:[^'\\\\\\n]|\\\\.)*'", "''").replaceAll("\"(?:[^\"\\\\\\n]|\\\\.)*\"", "\"\"");
    }
}
