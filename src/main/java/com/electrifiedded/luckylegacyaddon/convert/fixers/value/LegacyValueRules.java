package com.electrifiedded.luckylegacyaddon.convert.fixers.value;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whole-line repairs for author mistakes that the 1.8 Lucky parser tolerated (or silently ignored)
 * but the 1.12 parser rejects with "Error processing value".
 */
public final class LegacyValueRules {
    private LegacyValueRules() {}

    private static final Map<String, String> RANDOM_VARS = new HashMap<>();
    static {
        RANDOM_VARS.put("PotionDamage", "#randPotionDamage");
        RANDOM_VARS.put("Potion", "#randPotion");
        RANDOM_VARS.put("PotionEffect", "#randPotion");
        RANDOM_VARS.put("SpawnEgg", "#randSpawnEgg");
        RANDOM_VARS.put("SpawnEggDamage", "#randSpawnEggDamage");
        RANDOM_VARS.put("FireworkRocket", "#randFireworksRocket");
        RANDOM_VARS.put("FireworksRocket", "#randFireworksRocket");
        RANDOM_VARS.put("Enchantment", "#randEnchantment");
        RANDOM_VARS.put("PosNeg", "#randPosNeg");
        RANDOM_VARS.put("List", "#randList");
        RANDOM_VARS.put("LaunchMotion", "#randLaunchMotion");
    }

    private static final Pattern QUOTED_HASH = Pattern.compile("'#'");
    private static final Pattern RANDOM_CALL = Pattern.compile("#random\\(");
    private static final Pattern RANDOM_VAR = Pattern.compile("#random([A-Z][A-Za-z]*)");
    /** {@code amount=#rand,amount=#rand(4,8)}: drop the bare duplicate. */
    private static final Pattern BARE_RAND_DUP = Pattern.compile("(\\w+)=#rand,(?=\\1=)");
    private static final Pattern BARE_RAND = Pattern.compile("=#rand(?![\\w(])");
    /** {@code (...)amount=5} / {@code (...)@amount=0.5}: missing comma after a compound/function value. */
    private static final Pattern GLUED_KEY = Pattern.compile("\\)@?(?!luck=|chance=)([a-zA-Z][a-zA-Z]*)=");
    /** {@code (IsElder:1)} / {@code (id:chicken)}: mojangson key separator inside a Lucky compound. */
    private static final Pattern COLON_PAIR = Pattern.compile("(?<=[(,])(id|[A-Z]\\w*):(?=[\\w\"$#-])");
    /** {@code Name=$1,Some text,Lore=..}: unquoted name containing commas. */
    private static final Pattern UNQUOTED_NAME = Pattern.compile("Name=(?![\"(\\[#])([^=()\\[\\]\"]*?,[^=()\\[\\]\"]*?)(?=,[A-Za-z]+=|\\))");
    /** {@code (..."])} where the list was never opened. */
    private static final Pattern QUOTE_BRACKET_PAREN = Pattern.compile("\"\\]\\)");

    /** {@code amount=64""@chance} - a stray closing quote that the syntax pass paired up. */
    private static final Pattern TRAILING_DOUBLE_QUOTE = Pattern.compile("(?<=[\\w)])\"\"(?=@|$)");
    /** {@code amount=20e} - typo letter after an integer. */
    private static final Pattern NUMBER_TYPO = Pattern.compile("(?<=(?:amount|damage|delay)=)(\\d+)[a-z](?=[@,;)]|$)");

    /** Line repairs that must run before the drop-syntax pass (it would otherwise "balance" them wrongly). */
    public static String preSyntax(String text) {
        if (text.indexOf("\"])") < 0) return text;
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++)
            if (lines[i].contains("\"])") && !balancedBrackets(lines[i])) lines[i] = QUOTE_BRACKET_PAREN.matcher(lines[i]).replaceAll("\")");
        return String.join("\n", lines);
    }

    static String apply(String s, Stats st) {
        String o = s;
        if (s.contains("'#'")) s = QUOTED_HASH.matcher(s).replaceAll("#");
        if (s.contains("#random")) {
            s = RANDOM_CALL.matcher(s).replaceAll("#rand(");
            Matcher m = RANDOM_VAR.matcher(s);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                String r = RANDOM_VARS.get(m.group(1));
                m.appendReplacement(sb, Matcher.quoteReplacement(r != null ? r : m.group()));
            }
            m.appendTail(sb);
            s = sb.toString();
        }
        if (s.contains("#rand")) {
            s = BARE_RAND_DUP.matcher(s).replaceAll("");
            s = BARE_RAND.matcher(s).replaceAll("=#rand(1,3)");
        }
        s = mojangson(s);
        s = outsideQuotes(s, GLUED_KEY, "),$1=");
        s = outsideQuotes(s, COLON_PAIR, "$1=");
        s = s.replace("(IsElder=", "(Elder=");
        s = UNQUOTED_NAME.matcher(s).replaceAll("Name=\"$1\"");
        if (!balancedBrackets(s)) s = QUOTE_BRACKET_PAREN.matcher(s).replaceAll("\")");
        s = strayQuoteAfterParen(s);
        s = TRAILING_DOUBLE_QUOTE.matcher(s).replaceAll("");
        s = NUMBER_TYPO.matcher(s).replaceAll("$1");
        if (!s.equals(o)) st.count("legacy-value-rules");
        return s;
    }

    /** Applies {@code p} only where the match starts outside a double-quoted string. */
    private static String outsideQuotes(String s, Pattern p, String repl) {
        Matcher m = p.matcher(s);
        if (!m.find()) return s;
        boolean[] q = quoteMask(s);
        StringBuffer sb = new StringBuffer();
        m.reset();
        while (m.find()) {
            if (q[m.start()]) m.appendReplacement(sb, Matcher.quoteReplacement(m.group()));
            else m.appendReplacement(sb, repl);
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static boolean[] quoteMask(String s) {
        boolean[] r = new boolean[s.length() + 1];
        boolean in = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) { r[i] = in; r[i + 1] = in; i++; continue; }
            if (c == '"') in = !in;
            r[i] = in;
        }
        return r;
    }

    private static boolean balancedBrackets(String s) {
        boolean[] q = quoteMask(s);
        int d = 0;
        for (int i = 0; i < s.length(); i++) {
            if (q[i]) continue;
            char c = s.charAt(i);
            if (c == '[') d++;
            else if (c == ']' && --d < 0) return false;
        }
        return d == 0;
    }

    /** {@code (...)"@luck}: one unpaired quote right after a closing paren. */
    private static String strayQuoteAfterParen(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') { i++; continue; }
            if (c == '"') n++;
        }
        if ((n & 1) == 0) return s;
        int i = s.lastIndexOf(")\"");
        if (i < 0) return s;
        int j = i + 2;
        if (j == s.length() || s.charAt(j) == '@' || s.charAt(j) == ',' || s.charAt(j) == ';')
            return s.substring(0, i + 1) + s.substring(j);
        return s;
    }

    /** {@code NBTTag={a:1,b:{c:"x"}}} (mojangson) -> {@code NBTTag=(a=1,b=(c="x"))}. */
    private static String mojangson(String s) {
        int k = s.indexOf("={");
        if (k < 0) return s;
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        while (k >= 0) {
            out.append(s, i, k + 1);
            int end = matchBrace(s, k + 1);
            if (end < 0) { i = k + 1; break; }
            out.append(convertMojang(s.substring(k + 1, end + 1)));
            i = end + 1;
            // trailing "" glued to the value (bad nested quoting) carries no meaning
            while (i + 1 < s.length() && s.charAt(i) == '"' && s.charAt(i + 1) == '"') i += 2;
            k = s.indexOf("={", i);
        }
        out.append(s.substring(i));
        return out.toString();
    }

    private static int matchBrace(String s, int start) {
        int d = 0;
        boolean in = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') { i++; continue; }
            if (c == '"') in = !in;
            if (in) continue;
            if (c == '{') d++;
            else if (c == '}' && --d == 0) return i;
        }
        return -1;
    }

    private static String convertMojang(String v) {
        StringBuilder b = new StringBuilder(v.length());
        boolean in = false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\' && i + 1 < v.length()) { b.append(c).append(v.charAt(++i)); continue; }
            if (c == '"') in = !in;
            if (!in) {
                if (c == '{') c = '(';
                else if (c == '}') c = ')';
                else if (c == ':' && i > 0 && Character.isLetterOrDigit(v.charAt(i - 1))) c = '=';
            }
            b.append(c);
        }
        return b.toString();
    }
}
