package com.lorong.vpn;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parser link vless:// dan vmess:// menjadi outbound Xray JSON.
 * Protokolnya sendiri dijalankan Xray core (libv2ray), bukan ditulis ulang.
 */
public final class LinkParser {

    public static final class Server {
        public String id;
        public String name;
        public String protocol; // vless / vmess
        public String address;
        public int port;
        public String link;          // link asli
        public String outboundJson;  // outbound Xray siap pakai

        public String subtitle() {
            return protocol.toUpperCase() + "  •  " + address + ":" + port;
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name);
            o.put("protocol", protocol);
            o.put("address", address);
            o.put("port", port);
            o.put("link", link);
            o.put("outbound", outboundJson);
            return o;
        }

        static Server fromJson(JSONObject o) {
            Server s = new Server();
            s.id = o.optString("id");
            s.name = o.optString("name");
            s.protocol = o.optString("protocol");
            s.address = o.optString("address");
            s.port = o.optInt("port");
            s.link = o.optString("link");
            s.outboundJson = o.optString("outbound");
            return s;
        }
    }

    private LinkParser() {}

    public static Server parse(String rawLink) throws Exception {
        String link = rawLink == null ? "" : rawLink.trim();
        if (link.startsWith("vless://")) return parseVless(link);
        if (link.startsWith("vmess://")) return parseVmess(link);
        throw new IllegalArgumentException("Link harus diawali vless:// atau vmess://");
    }

    // ---------- VLESS ----------
    private static Server parseVless(String link) throws Exception {
        String body = link.substring("vless://".length());
        String name = "";
        int hash = body.indexOf('#');
        if (hash >= 0) {
            name = decode(body.substring(hash + 1));
            body = body.substring(0, hash);
        }
        Map<String, String> q = new LinkedHashMap<>();
        int qm = body.indexOf('?');
        if (qm >= 0) {
            parseQuery(body.substring(qm + 1), q);
            body = body.substring(0, qm);
        }
        int at = body.lastIndexOf('@');
        if (at < 0) throw new IllegalArgumentException("Link VLESS tidak ada UUID@alamat");
        String uuid = decode(body.substring(0, at));
        String hostPort = body.substring(at + 1);
        String[] hp = splitHostPort(hostPort);
        String address = hp[0];
        int port = Integer.parseInt(hp[1]);

        JSONObject user = new JSONObject();
        user.put("id", uuid);
        user.put("encryption", q.getOrDefault("encryption", "none"));
        String flow = q.get("flow");
        if (flow != null && !flow.isEmpty()) user.put("flow", flow);
        user.put("level", 8);

        // Format Xray: settings.vnext[0] = {address, port, users[]}.
        // Tanpa vnext core membaca user kosong -> "invalid UUID: ".
        JSONObject vnext = new JSONObject();
        vnext.put("address", address);
        vnext.put("port", port);
        vnext.put("users", new JSONArray().put(user));
        JSONObject settings = new JSONObject();
        settings.put("vnext", new JSONArray().put(vnext));

        JSONObject outbound = new JSONObject();
        outbound.put("tag", "proxy");
        outbound.put("protocol", "vless");
        outbound.put("settings", settings);
        outbound.put("streamSettings", streamSettings(
                q.getOrDefault("type", "tcp"),
                q.getOrDefault("security", "none"),
                q));
        outbound.put("mux", new JSONObject().put("enabled", false));

        Server s = base(link, "vless", name, address, port);
        s.outboundJson = outbound.toString();
        return s;
    }

    // ---------- VMess ----------
    private static Server parseVmess(String link) throws Exception {
        String b64 = link.substring("vmess://".length()).trim();
        byte[] decoded;
        try {
            decoded = Base64.decode(b64, Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            decoded = Base64.decode(b64, Base64.URL_SAFE);
        }
        JSONObject v = new JSONObject(new String(decoded, StandardCharsets.UTF_8));
        String address = v.optString("add");
        int port = v.optInt("port", 0);
        if (port == 0) {
            try { port = Integer.parseInt(v.optString("port", "0")); }
            catch (NumberFormatException ignored) {}
        }
        String uuid = v.optString("id");
        if (address.isEmpty() || port <= 0 || uuid.isEmpty()) {
            throw new IllegalArgumentException("Isi link VMess tidak lengkap (add/port/id)");
        }

        JSONObject user = new JSONObject();
        user.put("id", uuid);
        user.put("alterId", v.optInt("aid", 0));
        user.put("security", v.optString("scy", "auto"));
        user.put("level", 8);

        // Format Xray: settings.vnext[0] = {address, port, users[]}.
        JSONObject vnext = new JSONObject();
        vnext.put("address", address);
        vnext.put("port", port);
        vnext.put("users", new JSONArray().put(user));
        JSONObject settings = new JSONObject();
        settings.put("vnext", new JSONArray().put(vnext));

        Map<String, String> q = new LinkedHashMap<>();
        q.put("host", v.optString("host"));
        q.put("path", v.optString("path"));
        q.put("headerType", v.optString("type"));
        q.put("sni", v.optString("sni"));
        q.put("alpn", v.optString("alpn"));
        q.put("fp", v.optString("fp"));
        q.put("serviceName", v.optString("path"));

        JSONObject outbound = new JSONObject();
        outbound.put("tag", "proxy");
        outbound.put("protocol", "vmess");
        outbound.put("settings", settings);
        outbound.put("streamSettings", streamSettings(
                v.optString("net", "tcp"),
                v.optString("tls", "none"),
                q));
        outbound.put("mux", new JSONObject().put("enabled", false));

        Server s = base(link, "vmess", v.optString("ps"), address, port);
        s.outboundJson = outbound.toString();
        return s;
    }

    // ---------- streamSettings bersama ----------
    private static JSONObject streamSettings(String network, String security,
                                             Map<String, String> q) throws Exception {
        if (network == null || network.isEmpty()) network = "tcp";
        if (security == null || security.isEmpty()) security = "none";
        JSONObject stream = new JSONObject();
        stream.put("network", network);
        stream.put("security", security);

        if ("tls".equals(security)) {
            JSONObject tls = new JSONObject();
            String sni = firstNonEmpty(q.get("sni"), q.get("host"));
            if (!sni.isEmpty()) tls.put("serverName", sni);
            String alpn = q.getOrDefault("alpn", "");
            if (!alpn.isEmpty()) {
                JSONArray arr = new JSONArray();
                for (String a : alpn.split(",")) arr.put(a.trim());
                tls.put("alpn", arr);
            }
            String fp = q.getOrDefault("fp", "");
            if (!fp.isEmpty()) tls.put("fingerprint", fp);
            tls.put("allowInsecure", "1".equals(q.get("allowInsecure")));
            stream.put("tlsSettings", tls);
        } else if ("reality".equals(security)) {
            JSONObject reality = new JSONObject();
            String sni = firstNonEmpty(q.get("sni"), q.get("host"));
            if (!sni.isEmpty()) reality.put("serverName", sni);
            reality.put("fingerprint", q.getOrDefault("fp", "chrome"));
            reality.put("publicKey", q.getOrDefault("pbk", ""));
            reality.put("shortId", q.getOrDefault("sid", ""));
            String spx = q.getOrDefault("spx", "");
            if (!spx.isEmpty()) reality.put("spiderX", spx);
            stream.put("realitySettings", reality);
        }

        switch (network) {
            case "ws": {
                JSONObject ws = new JSONObject();
                ws.put("path", q.getOrDefault("path", "/"));
                String host = q.getOrDefault("host", "");
                if (!host.isEmpty()) {
                    ws.put("headers", new JSONObject().put("Host", host));
                }
                stream.put("wsSettings", ws);
                break;
            }
            case "grpc": {
                JSONObject grpc = new JSONObject();
                grpc.put("serviceName", q.getOrDefault("serviceName", ""));
                grpc.put("multiMode", "multi".equals(q.get("mode")));
                stream.put("grpcSettings", grpc);
                break;
            }
            case "httpupgrade": {
                JSONObject hu = new JSONObject();
                hu.put("path", q.getOrDefault("path", "/"));
                String host = q.getOrDefault("host", "");
                if (!host.isEmpty()) hu.put("host", host);
                stream.put("httpupgradeSettings", hu);
                break;
            }
            case "xhttp": {
                JSONObject xh = new JSONObject();
                xh.put("path", q.getOrDefault("path", "/"));
                String host = q.getOrDefault("host", "");
                if (!host.isEmpty()) xh.put("host", host);
                String mode = q.getOrDefault("mode", "");
                if (!mode.isEmpty()) xh.put("mode", mode);
                stream.put("xhttpSettings", xh);
                break;
            }
            case "tcp":
            default: {
                if ("http".equals(q.get("headerType"))) {
                    JSONObject header = new JSONObject();
                    header.put("type", "http");
                    JSONObject request = new JSONObject();
                    request.put("version", "1.1");
                    request.put("method", "GET");
                    JSONArray paths = new JSONArray();
                    paths.put(q.getOrDefault("path", "/"));
                    request.put("path", paths);
                    String host = q.getOrDefault("host", "");
                    if (!host.isEmpty()) {
                        JSONObject headers = new JSONObject();
                        JSONArray hosts = new JSONArray();
                        for (String h : host.split(",")) hosts.put(h.trim());
                        headers.put("Host", hosts);
                        request.put("headers", headers);
                    }
                    header.put("request", request);
                    stream.put("tcpSettings", new JSONObject().put("header", header));
                }
                break;
            }
        }
        return stream;
    }

    // ---------- util ----------
    private static Server base(String link, String protocol, String name,
                               String address, int port) {
        Server s = new Server();
        s.id = String.valueOf(System.nanoTime());
        s.protocol = protocol;
        s.address = address;
        s.port = port;
        s.link = link;
        s.name = (name == null || name.trim().isEmpty())
                ? protocol.toUpperCase() + " " + address : name.trim();
        return s;
    }

    private static String[] splitHostPort(String hostPort) {
        hostPort = hostPort.trim();
        if (hostPort.startsWith("[")) { // IPv6
            int close = hostPort.indexOf(']');
            String host = hostPort.substring(1, close);
            String port = hostPort.substring(close + 2);
            return new String[]{host, port};
        }
        int colon = hostPort.lastIndexOf(':');
        if (colon < 0) throw new IllegalArgumentException("Alamat server tidak ada port-nya");
        return new String[]{hostPort.substring(0, colon), hostPort.substring(colon + 1)};
    }

    private static void parseQuery(String query, Map<String, String> out) {
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            if (eq < 0) {
                out.put(decode(pair), "");
            } else {
                out.put(decode(pair.substring(0, eq)), decode(pair.substring(eq + 1)));
            }
        }
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return s;
        }
    }

    private static String firstNonEmpty(String a, String b) {
        if (a != null && !a.isEmpty()) return a;
        return b == null ? "" : b;
    }

    // ---------- penyimpanan daftar server ----------
    public static final class Store {
        private static final String PREF = "lorong_servers";
        private final SharedPreferences prefs;

        public Store(Context context) {
            prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        }

        public List<Server> list() {
            List<Server> out = new ArrayList<>();
            boolean migrated = false;
            try {
                JSONArray arr = new JSONArray(prefs.getString("servers", "[]"));
                for (int i = 0; i < arr.length(); i++) {
                    Server s = Server.fromJson(arr.getJSONObject(i));
                    // Migrasi: outbound tersimpan versi lama bisa berformat
                    // usang (mis. settings flat tanpa vnext di v1.0.1, yang
                    // bikin core gagal "invalid UUID"). Parse ulang dari
                    // link asli; id + nama lama dipertahankan supaya
                    // pilihan server tidak berubah dan tidak perlu impor
                    // ulang. Parse gagal -> server lama dibiarkan apa adanya.
                    if (s.link != null && !s.link.trim().isEmpty()) {
                        try {
                            Server fresh = parse(s.link);
                            if (!fresh.outboundJson.equals(s.outboundJson)) {
                                fresh.id = s.id;
                                if (s.name != null && !s.name.trim().isEmpty()) {
                                    fresh.name = s.name;
                                }
                                s = fresh;
                                migrated = true;
                            }
                        } catch (Exception ignored) {
                            // link rusak/format lain: jangan hilangkan server
                        }
                    }
                    out.add(s);
                }
            } catch (Exception ignored) {
            }
            if (migrated) saveAll(out);
            return out;
        }

        public void saveAll(List<Server> servers) {
            try {
                JSONArray arr = new JSONArray();
                for (Server s : servers) arr.put(s.toJson());
                prefs.edit().putString("servers", arr.toString()).apply();
            } catch (Exception ignored) {
            }
        }

        public String selectedId() {
            return prefs.getString("selected", "");
        }

        public void setSelectedId(String id) {
            prefs.edit().putString("selected", id).apply();
        }
    }
}
