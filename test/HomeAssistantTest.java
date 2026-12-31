package local.glowsync;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import local.glowsync.HomeAssistant.Rule;

public final class HomeAssistantTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    private static void same(String want, String got) { check(java.util.Objects.equals(want, got), want + " expected, got " + got); }

    private static IOException fails(String address, String entity) {
        try { HomeAssistant.ask(address, "good", entity); } catch (IOException e) { return e; }
        throw new AssertionError("should fail: " + entity);
    }

    public static void main(String[] args) throws Exception {
        List<Rule> rules = HomeAssistant.rules(
                "binary_sensor.handheld;media_player.console = on, playing\n media_player.tv app_id=com.example.hdmi ; media_player.tv source = HDMI 1;");
        check(rules.size() == 4, "four rules");
        check(rules.get(0).matches("on", null) && !rules.get(0).matches("off", null), "on is the default");
        check(rules.get(1).matches("playing", null) && !rules.get(1).matches("idle", null) && !rules.get(1).matches("unavailable", null), "states");
        Rule app = rules.get(2);
        check(app.matches("on", "com.example.hdmi") && !app.matches("on", "com.plexapp.android") && !app.matches("on", null), "attributes");
        check(!app.matches("off", "com.example.hdmi") && !app.matches("unavailable", "com.example.hdmi"), "old attributes don't count");
        check(rules.get(3).matches("on", "hdmi 1"), "values may have spaces");
        for (String bad : new String[] {"", " ; ", "console", "media_player.tv app_id", "media_player.tv =", "media_player.tv = on,,x",
                "media_player.tv/../x = on", "a.b;".repeat(HomeAssistant.MOST + 1)}) {
            boolean refused = false;
            try { HomeAssistant.rules(bad); } catch (IllegalArgumentException e) { refused = true; }
            check(refused, "should be refused: " + bad);
        }

        same("http://192.0.2.5:8123", HomeAssistant.address(" 192.0.2.5 "));
        same("http://192.0.2.5:9000", HomeAssistant.address("192.0.2.5:9000/"));
        same("http://ha.example", HomeAssistant.address("http://ha.example"));
        same("https://ha.example", HomeAssistant.address("https://ha.example/"));
        for (String bad : new String[] {"", "ftp://ha.example", "http://me:secret@ha.example", "http://ha.example/x", "a b"})
            same(null, HomeAssistant.address(bad));
        check(HomeAssistant.token("abc.DEF-1_2") && !HomeAssistant.token("a\nb") && !HomeAssistant.token(""), "tokens");

        AtomicInteger leaked = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            int code = path.endsWith(".tv") ? 200 : path.endsWith(".refused") ? 401 : path.endsWith(".moved") ? 302 : 404;
            if (!"Bearer good".equals(exchange.getRequestHeaders().getFirst("Authorization"))) code = 401;
            if (path.equals("/elsewhere")) leaked.incrementAndGet();
            if (code == 302) exchange.getResponseHeaders().add("Location", "/elsewhere");
            byte[] body = "{\"state\":\"on\"}".getBytes();
            exchange.sendResponseHeaders(code, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String address = "http://127.0.0.1:" + server.getAddress().getPort();
            same("{\"state\":\"on\"}", HomeAssistant.ask(address, "good", "media_player.tv"));
            System.setProperty("http.proxyHost", "127.0.0.1");  // nothing listens there
            System.setProperty("http.proxyPort", "1");
            System.setProperty("http.nonProxyHosts", "");
            same("{\"state\":\"on\"}", HomeAssistant.ask(address, "good", "media_player.tv"));
            check(fails(address, "media_player.refused") instanceof HomeAssistant.Refused, "a refused token is told apart");
            check(fails(address, "media_player.none") instanceof HomeAssistant.NotFound, "an unknown entity is told apart");
            fails(address, "media_player.moved");
            check(leaked.get() == 0, "redirects aren't followed");
        } finally {
            server.stop(0);
        }
        check(fails("http://192.0.2.5:8123", "media_player.tv").getMessage().contains("https"), "no token over http outside home");
        System.out.println("Home Assistant tests passed");
    }
}
