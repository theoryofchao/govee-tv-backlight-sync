package local.glowsync;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** Asks a Home Assistant server about entities the user chose. Only reads. No Android code. */
final class HomeAssistant {
    /** Home Assistant refused the token. Asking again could get this TV blocked. */
    static final class Refused extends IOException {
        Refused(int code) { super("Home Assistant refused the token (" + code + ")"); }
    }
    static final class NotFound extends IOException {
        NotFound(String entity) { super("Home Assistant doesn't know " + entity); }
    }

    /** When the camera should have the lights: an entity's state, or one of its attributes, has one of these values. */
    static final class Rule {
        final String entity, attribute;  // no attribute: the state itself
        private final String[] values;

        private Rule(String entity, String attribute, String[] values) {
            this.entity = entity;
            this.attribute = attribute;
            this.values = values;
        }

        /** `value` is that of the attribute, or null if the entity doesn't have it now. */
        boolean matches(String state, String value) {
            if (attribute != null && (state.equals("off") || state.equals("unavailable") || state.equals("unknown"))) return false;
            String now = attribute == null ? state : value;
            for (String v : values) if (v.equalsIgnoreCase(now)) return true;
            return false;
        }
    }

    static final int MOST = 10;
    private static final Pattern RULE = Pattern.compile("([a-z0-9_]+\\.[a-z0-9_]+)(?:\\s+([^\\s=]+))?\\s*(?:=(.*))?");

    /**
     * Reads rules separated by ; or new lines. Without a value, "on" is meant:
     *   binary_sensor.console; media_player.console = on, playing; media_player.tv app_id = com.example.hdmi
     */
    static List<Rule> rules(String text) {
        List<Rule> rules = new ArrayList<>();
        for (String part : text.split("[;\n]")) {
            part = part.trim();
            if (part.isEmpty()) continue;
            Matcher m = RULE.matcher(part);
            if (!m.matches() || m.group(2) != null && m.group(3) == null) throw new IllegalArgumentException("Can't read: " + part);
            String[] values = m.group(3) == null ? new String[] {"on"} : m.group(3).trim().split("\\s*,\\s*");
            for (String v : values) if (v.isEmpty()) throw new IllegalArgumentException("A value is missing: " + part);
            rules.add(new Rule(m.group(1), m.group(2), values));
        }
        if (rules.isEmpty()) throw new IllegalArgumentException("Enter at least one entity");
        if (rules.size() > MOST) throw new IllegalArgumentException("Enter at most " + MOST + " rules");
        return rules;
    }

    /** Completes an address such as 192.0.2.5 to http://192.0.2.5:8123. Null if it can't be one. */
    static String address(String typed) {
        String text = typed.trim();
        boolean bare = !text.contains("://");
        try {
            URI uri = new URI(bare ? "http://" + text : text);
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                    || !scheme.equals("http") && !scheme.equals("https") || !uri.getPath().matches("/*")) return null;
            int port = uri.getPort() < 0 && bare ? 8123 : uri.getPort();
            return scheme + "://" + uri.getHost() + (port < 0 ? "" : ":" + port);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static boolean token(String text) { return text.matches("[A-Za-z0-9._~+/=-]+"); }

    /** The entity's state as JSON. */
    static String ask(String address, String token, String entity) throws IOException {
        URL url = new URL(address + "/api/states/" + entity);
        boolean plain = url.getProtocol().equals("http");
        if (plain) {
            // The token isn't encrypted over http, so keep it inside the home network, and away from any proxy.
            InetAddress to = InetAddress.getByName(url.getHost());
            if (!to.isSiteLocalAddress() && !to.isLoopbackAddress() && !to.isLinkLocalAddress())
                throw new IOException("outside your home network, Home Assistant needs an https address");
        }
        HttpURLConnection http = (HttpURLConnection) (plain ? url.openConnection(Proxy.NO_PROXY) : url.openConnection());
        try {
            http.setConnectTimeout(3000);
            http.setReadTimeout(3000);
            http.setInstanceFollowRedirects(false);  // never hand the token to another address
            http.setUseCaches(false);
            http.setRequestProperty("Authorization", "Bearer " + token);
            int code = http.getResponseCode();
            if (code == 401 || code == 403) throw new Refused(code);
            if (code == 404) throw new NotFound(entity);
            if (code != 200) throw new IOException("Home Assistant answered " + code);
            try (InputStream in = http.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] part = new byte[4096];
                for (int n; (n = in.read(part)) > 0; ) {
                    out.write(part, 0, n);
                    if (out.size() > 200000) throw new IOException("Home Assistant's answer is too long");
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            http.disconnect();
        }
    }
}
