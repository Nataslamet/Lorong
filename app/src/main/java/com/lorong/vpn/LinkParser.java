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
 * Parser link vless://, vmess://, trojan:// dan ss:// menjadi outbound
 * Xray JSON. Protokolnya sendiri dijalankan Xray core (libv2ray), bukan
 * ditulis ulang.
 */
public final class LinkParser {

    public static final class Server {
        public String id;
        public String name;
        public String protocol; // vless / vmess / trojan / shadowsocks
        public String address;
        public int port;
        public String link;          // link asli
        public String outboundJson;  // outbound Xray siap pakai
        public String group = "";    // nama grup/subscription, "" = manual
        public String subId = "";    // id subscription asal, "" = manual
        public long pingMs = -1;     // hasil ping terakhir, -1 = belum
        // true = profil pernah diedit manual lewat formulir Edit profil
        // (tanda "Edit manual" di daftar; edit memutus dari subscription).
        public boolean manualEdited = false;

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
            o.put("group", group == null ? "" : group);
            o.put("subId", subId == null ? "" : subId);
            o.put("pingMs", pingMs);
            o.put("manualEdited", manualEdited);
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
            // Data lama (v1.0.x) belum punya field ini -> default.
            s.group = o.optString("group", "");
            s.subId = o.optString("subId", "");
            s.pingMs = o.optLong("pingMs", -1);
            s.manualEdited = o.optBoolean("manualEdited", false);
            return s;
        }
    }

    /** Satu subscription (URL daftar server) yang disimpan user. */
    public static final class Subscription {
        public String id = "";
        public String name = "";
        public String url = "";
        public long updatedAt = 0; // epoch ms update terakhir, 0 = belum

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id == null ? "" : id);
            o.put("name", name == null ? "" : name);
            o.put("url", url == null ? "" : url);
            o.put("updatedAt", updatedAt);
            return o;
        }

        static Subscription fromJson(JSONObject o) {
            Subscription s = new Subscription();
            s.id = o.optString("id", "");
            s.name = o.optString("name", "");
            s.url = o.optString("url", "");
            s.updatedAt = o.optLong("updatedAt", 0);
            return s;
        }
    }

    private LinkParser() {}

    public static Server parse(String rawLink) throws Exception {
        String link = rawLink == null ? "" : rawLink.trim();
        if (link.startsWith("vless://")) return parseVless(link);
        if (link.startsWith("vmess://")) return parseVmess(link);
        if (link.startsWith("trojan://")) return parseTrojan(link);
        if (link.startsWith("ss://")) return parseShadowsocks(link);
        throw new IllegalArgumentException(
                "Link harus diawali vless://, vmess://, trojan:// atau ss://");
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
        byte[] decoded = decodeBase64(b64);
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

    // ---------- Trojan ----------
    private static Server parseTrojan(String link) throws Exception {
        String body = link.substring("trojan://".length());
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
        if (at < 0) throw new IllegalArgumentException("Link Trojan tidak ada password@alamat");
        String password = decode(body.substring(0, at));
        String[] hp = splitHostPort(body.substring(at + 1));
        String address = hp[0];
        int port = Integer.parseInt(hp[1]);
        if (password.isEmpty() || address.isEmpty() || port <= 0) {
            throw new IllegalArgumentException("Isi link Trojan tidak lengkap (password/alamat/port)");
        }

        // Format Xray: settings.servers[0] = {address, port, password}.
        JSONObject server = new JSONObject();
        server.put("address", address);
        server.put("port", port);
        server.put("password", password);
        server.put("level", 8);
        JSONObject settings = new JSONObject();
        settings.put("servers", new JSONArray().put(server));

        JSONObject outbound = new JSONObject();
        outbound.put("tag", "proxy");
        outbound.put("protocol", "trojan");
        outbound.put("settings", settings);
        outbound.put("streamSettings", streamSettings(
                q.getOrDefault("type", "tcp"),
                firstNonEmpty(q.get("security"), "tls"),
                q));
        outbound.put("mux", new JSONObject().put("enabled", false));

        Server s = base(link, "trojan", name, address, port);
        s.outboundJson = outbound.toString();
        return s;
    }

    // ---------- Shadowsocks ----------
    private static Server parseShadowsocks(String link) throws Exception {
        String body = link.substring("ss://".length());
        String name = "";
        int hash = body.indexOf('#');
        if (hash >= 0) {
            name = decode(body.substring(hash + 1));
            body = body.substring(0, hash);
        }
        int qm = body.indexOf('?');
        if (qm >= 0) {
            Map<String, String> q = new LinkedHashMap<>();
            parseQuery(body.substring(qm + 1), q);
            body = body.substring(0, qm);
            String plugin = q.get("plugin");
            if (plugin != null && !plugin.isEmpty()) {
                throw new IllegalArgumentException("plugin Shadowsocks belum didukung");
            }
        }

        String method;
        String password;
        String address;
        int port;
        int at = body.lastIndexOf('@');
        if (at >= 0) {
            // SIP002: ss://base64(method:password)@host:port atau
            // userinfo polos ss://method:password@host:port.
            String userinfo = body.substring(0, at);
            String hostPort = body.substring(at + 1);
            if (hostPort.endsWith("/")) {
                hostPort = hostPort.substring(0, hostPort.length() - 1);
            }
            String[] hp = splitHostPort(hostPort);
            address = hp[0];
            port = Integer.parseInt(hp[1]);
            if (userinfo.contains(":")) {
                int colon = userinfo.indexOf(':');
                method = decode(userinfo.substring(0, colon));
                password = decode(userinfo.substring(colon + 1));
            } else {
                String decoded = new String(
                        decodeBase64(decode(userinfo)), StandardCharsets.UTF_8);
                int colon = decoded.indexOf(':');
                if (colon < 0) {
                    throw new IllegalArgumentException(
                            "Userinfo Shadowsocks bukan method:password");
                }
                method = decoded.substring(0, colon);
                password = decoded.substring(colon + 1);
            }
        } else {
            // Legacy: ss://base64(method:password@host:port)
            String decoded = new String(decodeBase64(body), StandardCharsets.UTF_8);
            int dat = decoded.lastIndexOf('@');
            int colon = decoded.indexOf(':');
            if (dat < 0 || colon < 0 || colon > dat) {
                throw new IllegalArgumentException(
                        "Link Shadowsocks legacy bukan method:password@alamat:port");
            }
            method = decoded.substring(0, colon);
            password = decoded.substring(colon + 1, dat);
            String[] hp = splitHostPort(decoded.substring(dat + 1));
            address = hp[0];
            port = Integer.parseInt(hp[1]);
        }
        if (method.isEmpty() || password.isEmpty() || address.isEmpty() || port <= 0) {
            throw new IllegalArgumentException(
                    "Isi link Shadowsocks tidak lengkap (method/password/alamat/port)");
        }

        // Format Xray: settings.servers[0] = {address, port, method, password}.
        JSONObject server = new JSONObject();
        server.put("address", address);
        server.put("port", port);
        server.put("method", method);
        server.put("password", password);
        server.put("level", 8);
        JSONObject settings = new JSONObject();
        settings.put("servers", new JSONArray().put(server));

        JSONObject outbound = new JSONObject();
        outbound.put("tag", "proxy");
        outbound.put("protocol", "shadowsocks");
        outbound.put("settings", settings);
        outbound.put("streamSettings",
                streamSettings("tcp", "none", new LinkedHashMap<>()));
        outbound.put("mux", new JSONObject().put("enabled", false));

        Server s = base(link, "shadowsocks", name, address, port);
        s.outboundJson = outbound.toString();
        return s;
    }

    // ---------- profil (formulir edit / tambah manual) ----------
    /**
     * Profil server dalam bentuk field formulir. Dipakai Edit profil
     * dan Tambah profil manual. build() memvalidasi, menyusun link
     * baru, lalu mem-parse link itu sendiri — jadi outbound tersimpan
     * selalu persis hasil parse link tersimpan (konsisten dua arah).
     *
     * Bug host ada dua field terpisah karena di dunia inject sering
     * beda: bugSni -> tlsSettings/realitySettings.serverName,
     * bugHost -> header Host (ws/httpupgrade/xhttp/tcp-http) atau
     * authority (grpc). Kosong = pakai alamat server: nilai efektif
     * alamat server yang ditulis ke link/outbound, tidak pernah
     * string kosong. Saat profil dibaca dari server, bug yang sama
     * persis dengan alamat server ditampilkan kosong lagi.
     */
    public static final class Profile {
        public String protocol = "vless"; // vless/vmess/trojan/shadowsocks
        public String name = "";
        public String address = "";
        public int port = 443;
        public String credential = "";    // UUID (vless/vmess) / password
        public String method = "aes-256-gcm"; // shadowsocks
        public int alterId = 0;           // vmess
        public String vmessSecurity = "auto";
        public String encryption = "none"; // vless
        public String flow = "";           // vless
        public String transport = "tcp";   // tcp/ws/grpc/httpupgrade/xhttp
        public String path = "/";          // ws/httpupgrade/xhttp/tcp-http
        public String serviceName = "";    // grpc
        public String headerType = "none"; // tcp: none/http
        public String security = "none";   // none/tls/reality
        public String bugSni = "";         // Bug host (SNI)
        public String bugHost = "";        // Bug host (Host header)
        public String alpn = "";
        public String fingerprint = "";
        public boolean allowInsecure = false;
        public String realityPublicKey = "";
        public String realityShortId = "";
        public String spiderX = "";
        public String mode = "";           // grpc: ""/multi, xhttp: mode

        public boolean usesBugHost() {
            if ("shadowsocks".equals(protocol)) return false;
            switch (transport) {
                case "ws":
                case "grpc":
                case "httpupgrade":
                case "xhttp":
                    return true;
                case "tcp":
                    return "http".equals(headerType);
                default:
                    return false;
            }
        }

        /** Pesan error pertama, atau null bila profil valid. */
        public String validate() {
            String p = protocol == null ? "" : protocol.trim().toLowerCase();
            if (!p.equals("vless") && !p.equals("vmess")
                    && !p.equals("trojan") && !p.equals("shadowsocks")) {
                return "Protokol tidak dikenal: " + protocol;
            }
            String addr = address == null ? "" : address.trim();
            if (addr.isEmpty()) return "Alamat server tidak boleh kosong";
            if (addr.contains(" ") || addr.contains("://") || addr.contains("/")) {
                return "Alamat server tidak valid (tanpa spasi, tanpa http://, tanpa /)";
            }
            if (port < 1 || port > 65535) {
                return "Port harus angka 1-65535";
            }
            String cred = credential == null ? "" : credential.trim();
            if (p.equals("vless") || p.equals("vmess")) {
                if (!cred.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}"
                        + "-[0-9a-f]{4}-[0-9a-f]{12}")) {
                    return "UUID formatnya salah (contoh: "
                            + "11111111-2222-3333-4444-555555555555)";
                }
            } else if (cred.isEmpty()) {
                return "Password tidak boleh kosong";
            }
            if (p.equals("shadowsocks")
                    && (method == null || method.trim().isEmpty()
                    || method.trim().contains(" "))) {
                return "Method Shadowsocks tidak boleh kosong / tanpa spasi";
            }
            if (alterId < 0 || alterId > 65535) {
                return "AlterId harus angka 0-65535";
            }
            String t = transport == null ? "" : transport.trim().toLowerCase();
            if (!t.equals("tcp") && !t.equals("ws") && !t.equals("grpc")
                    && !t.equals("httpupgrade") && !t.equals("xhttp")) {
                return "Transport tidak dikenal: " + transport;
            }
            String sec = security == null ? "" : security.trim().toLowerCase();
            if (!sec.equals("none") && !sec.equals("tls") && !sec.equals("reality")) {
                return "Keamanan tidak dikenal: " + security;
            }
            if (p.equals("shadowsocks")) {
                if (bugSni != null && !bugSni.trim().isEmpty()
                        || bugHost != null && !bugHost.trim().isEmpty()) {
                    return "Bug host tidak dipakai di Shadowsocks "
                            + "(tidak ada TLS/transport di profil ini)";
                }
            } else {
                String sni = bugSni == null ? "" : bugSni.trim();
                if (!sni.isEmpty()) {
                    if (!isHostLike(sni)) {
                        return "Bug host (SNI) tidak valid (nama host saja, "
                                + "tanpa http:// dan tanpa /)";
                    }
                    if (sec.equals("none")) {
                        return "Bug host (SNI) hanya dipakai bila keamanan "
                                + "TLS atau Reality";
                    }
                }
                String host = bugHost == null ? "" : bugHost.trim();
                if (!host.isEmpty()) {
                    if (!isHostLike(host)) {
                        return "Bug host (Host header) tidak valid (nama host "
                                + "saja, tanpa http:// dan tanpa /)";
                    }
                    if (!usesBugHost()) {
                        return "Bug host (Host header) hanya dipakai di "
                                + "transport ws/grpc/httpupgrade/xhttp "
                                + "atau tcp dengan header http";
                    }
                }
                if (sec.equals("reality")
                        && (realityPublicKey == null
                        || realityPublicKey.trim().isEmpty())) {
                    return "Reality butuh Public key (pbk)";
                }
                if (flow != null && !flow.trim().isEmpty() && !p.equals("vless")) {
                    return "Flow hanya untuk VLESS";
                }
                if (path != null && path.contains(" ")) {
                    return "Path tidak boleh mengandung spasi";
                }
                if (serviceName != null && serviceName.contains(" ")) {
                    return "ServiceName tidak boleh mengandung spasi";
                }
            }
            return null;
        }

        private static boolean isHostLike(String value) {
            return value.matches("[A-Za-z0-9._\\-:,\\[\\]]+")
                    && !value.contains("://");
        }

        /** Parse port dari teks formulir; error jelas, bukan crash. */
        public static int parsePort(String text) {
            String t = text == null ? "" : text.trim();
            int value;
            try {
                value = Integer.parseInt(t);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        "Port harus angka 1-65535 (\"" + t + "\" bukan angka)");
            }
            if (value < 1 || value > 65535) {
                throw new IllegalArgumentException("Port harus angka 1-65535");
            }
            return value;
        }

        private String effectiveSni() {
            String sni = bugSni == null ? "" : bugSni.trim();
            return sni.isEmpty() ? address.trim() : sni;
        }

        private String effectiveHost() {
            String host = bugHost == null ? "" : bugHost.trim();
            return host.isEmpty() ? address.trim() : host;
        }

        private String normalizedPath() {
            String p = path == null ? "" : path.trim();
            if (p.isEmpty()) return "/";
            return p.startsWith("/") ? p : "/" + p;
        }

        /** Susun link dari field. Profil harus valid (validate()==null). */
        public String toLink() throws Exception {
            String p = protocol.trim().toLowerCase();
            String addr = address.trim();
            String hostPort = (addr.contains(":") && !addr.startsWith("[")
                    ? "[" + addr + "]" : addr) + ":" + port;
            String fragment = name == null || name.trim().isEmpty()
                    ? "" : "#" + encode(name.trim());
            if (p.equals("shadowsocks")) {
                String userinfo = Base64.encodeToString(
                        (method.trim() + ":" + credential)
                                .getBytes(StandardCharsets.UTF_8),
                        Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
                return "ss://" + userinfo + "@" + hostPort + fragment;
            }
            if (p.equals("vmess")) {
                JSONObject v = new JSONObject();
                v.put("v", "2");
                v.put("ps", name == null ? "" : name.trim());
                v.put("add", addr);
                v.put("port", String.valueOf(port));
                v.put("id", credential.trim());
                v.put("aid", String.valueOf(alterId));
                v.put("scy", vmessSecurity == null || vmessSecurity.trim().isEmpty()
                        ? "auto" : vmessSecurity.trim());
                v.put("net", transport.trim().toLowerCase());
                v.put("type", "tcp".equals(transport.trim().toLowerCase())
                        ? headerType.trim().toLowerCase() : "none");
                v.put("host", usesBugHost() ? effectiveHost() : "");
                v.put("path", "grpc".equals(transport.trim().toLowerCase())
                        ? (serviceName == null ? "" : serviceName.trim())
                        : normalizedPath());
                String sec = security.trim().toLowerCase();
                v.put("tls", sec);
                v.put("sni", sec.equals("none") ? "" : effectiveSni());
                v.put("alpn", alpn == null ? "" : alpn.trim());
                v.put("fp", fingerprint == null ? "" : fingerprint.trim());
                return "vmess://" + Base64.encodeToString(
                        v.toString().getBytes(StandardCharsets.UTF_8),
                        Base64.NO_WRAP);
            }
            // vless / trojan: query bersama
            Map<String, String> q = new LinkedHashMap<>();
            String sec = security.trim().toLowerCase();
            String t = transport.trim().toLowerCase();
            if (p.equals("vless")) {
                q.put("encryption", encryption == null
                        || encryption.trim().isEmpty()
                        ? "none" : encryption.trim());
                if (flow != null && !flow.trim().isEmpty()) {
                    q.put("flow", flow.trim());
                }
            }
            q.put("security", sec);
            q.put("type", t);
            if (t.equals("tcp") && "http".equals(headerType.trim().toLowerCase())) {
                q.put("headerType", "http");
            }
            if (usesBugHost()) q.put("host", effectiveHost());
            if (t.equals("ws") || t.equals("httpupgrade") || t.equals("xhttp")
                    || (t.equals("tcp")
                    && "http".equals(headerType.trim().toLowerCase()))) {
                q.put("path", normalizedPath());
            }
            if (t.equals("grpc")) {
                q.put("serviceName",
                        serviceName == null ? "" : serviceName.trim());
            }
            if (mode != null && !mode.trim().isEmpty()
                    && (t.equals("grpc") || t.equals("xhttp"))) {
                q.put("mode", mode.trim());
            }
            if (!sec.equals("none")) q.put("sni", effectiveSni());
            if (alpn != null && !alpn.trim().isEmpty()) q.put("alpn", alpn.trim());
            if (fingerprint != null && !fingerprint.trim().isEmpty()) {
                q.put("fp", fingerprint.trim());
            }
            if (allowInsecure && sec.equals("tls")) q.put("allowInsecure", "1");
            if (sec.equals("reality")) {
                q.put("pbk", realityPublicKey.trim());
                if (realityShortId != null && !realityShortId.trim().isEmpty()) {
                    q.put("sid", realityShortId.trim());
                }
                if (spiderX != null && !spiderX.trim().isEmpty()) {
                    q.put("spx", spiderX.trim());
                }
            }
            StringBuilder sb = new StringBuilder();
            sb.append(p).append("://").append(encode(credential.trim()))
                    .append('@').append(hostPort).append('?');
            boolean first = true;
            for (Map.Entry<String, String> e : q.entrySet()) {
                if (!first) sb.append('&');
                first = false;
                sb.append(e.getKey()).append('=').append(encode(e.getValue()));
            }
            sb.append(fragment);
            return sb.toString();
        }

        private static String encode(String value) {
            try {
                return java.net.URLEncoder.encode(value, "UTF-8")
                        .replace("+", "%20").replace("*", "%2A")
                        .replace("%7E", "~");
            } catch (UnsupportedEncodingException e) {
                return value;
            }
        }

        /** Baca field profil dari server tersimpan (outbound = sumber). */
        public static Profile fromServer(Server server) {
            Profile profile = new Profile();
            profile.protocol = server.protocol == null
                    ? "vless" : server.protocol;
            profile.name = server.name == null ? "" : server.name;
            profile.address = server.address == null ? "" : server.address;
            profile.port = server.port;
            JSONObject outbound = null;
            try {
                outbound = new JSONObject(server.outboundJson);
            } catch (Exception ignored) {
            }
            if (outbound == null) {
                try {
                    Server fresh = parse(server.link);
                    return fromServer(fresh);
                } catch (Exception ignored) {
                    return profile;
                }
            }
            try {
                JSONObject settings = outbound.optJSONObject("settings");
                if (settings != null && settings.has("vnext")) {
                    JSONObject vnext = settings.getJSONArray("vnext")
                            .getJSONObject(0);
                    profile.address = vnext.optString("address", profile.address);
                    profile.port = vnext.optInt("port", profile.port);
                    JSONObject user = vnext.getJSONArray("users")
                            .getJSONObject(0);
                    profile.credential = user.optString("id");
                    profile.alterId = user.optInt("alterId", 0);
                    profile.vmessSecurity = user.optString("security", "auto");
                    profile.encryption = user.optString("encryption", "none");
                    profile.flow = user.optString("flow", "");
                } else if (settings != null && settings.has("servers")) {
                    JSONObject srv = settings.getJSONArray("servers")
                            .getJSONObject(0);
                    profile.address = srv.optString("address", profile.address);
                    profile.port = srv.optInt("port", profile.port);
                    profile.credential = srv.optString("password");
                    profile.method = srv.optString("method", profile.method);
                }
                JSONObject stream = outbound.optJSONObject("streamSettings");
                if (stream != null) {
                    profile.transport = stream.optString("network", "tcp");
                    profile.security = stream.optString("security", "none");
                    JSONObject tls = stream.optJSONObject("tlsSettings");
                    if (tls != null) {
                        profile.bugSni = tls.optString("serverName", "");
                        profile.allowInsecure =
                                tls.optBoolean("allowInsecure", false);
                        profile.fingerprint = tls.optString("fingerprint", "");
                        JSONArray alpnArr = tls.optJSONArray("alpn");
                        if (alpnArr != null) {
                            StringBuilder sb = new StringBuilder();
                            for (int i = 0; i < alpnArr.length(); i++) {
                                if (i > 0) sb.append(',');
                                sb.append(alpnArr.optString(i));
                            }
                            profile.alpn = sb.toString();
                        }
                    }
                    JSONObject reality = stream.optJSONObject("realitySettings");
                    if (reality != null) {
                        profile.bugSni = reality.optString("serverName", "");
                        profile.fingerprint =
                                reality.optString("fingerprint", "");
                        profile.realityPublicKey =
                                reality.optString("publicKey", "");
                        profile.realityShortId =
                                reality.optString("shortId", "");
                        profile.spiderX = reality.optString("spiderX", "");
                    }
                    JSONObject ws = stream.optJSONObject("wsSettings");
                    if (ws != null) {
                        profile.path = ws.optString("path", "/");
                        JSONObject headers = ws.optJSONObject("headers");
                        if (headers != null) {
                            profile.bugHost = headers.optString("Host", "");
                        }
                    }
                    JSONObject grpc = stream.optJSONObject("grpcSettings");
                    if (grpc != null) {
                        profile.serviceName =
                                grpc.optString("serviceName", "");
                        profile.bugHost = grpc.optString("authority", "");
                        profile.mode = grpc.optBoolean("multiMode", false)
                                ? "multi" : "";
                    }
                    JSONObject hu = stream.optJSONObject("httpupgradeSettings");
                    if (hu != null) {
                        profile.path = hu.optString("path", "/");
                        profile.bugHost = hu.optString("host", "");
                    }
                    JSONObject xh = stream.optJSONObject("xhttpSettings");
                    if (xh != null) {
                        profile.path = xh.optString("path", "/");
                        profile.bugHost = xh.optString("host", "");
                        profile.mode = xh.optString("mode", "");
                    }
                    JSONObject tcp = stream.optJSONObject("tcpSettings");
                    if (tcp != null) {
                        JSONObject header = tcp.optJSONObject("header");
                        if (header != null
                                && "http".equals(header.optString("type"))) {
                            profile.headerType = "http";
                            JSONObject request = header.optJSONObject("request");
                            if (request != null) {
                                JSONArray paths = request.optJSONArray("path");
                                if (paths != null && paths.length() > 0) {
                                    profile.path = paths.optString(0, "/");
                                }
                                JSONObject headers =
                                        request.optJSONObject("headers");
                                if (headers != null) {
                                    JSONArray hosts =
                                            headers.optJSONArray("Host");
                                    if (hosts != null && hosts.length() > 0) {
                                        StringBuilder sb = new StringBuilder();
                                        for (int i = 0; i < hosts.length(); i++) {
                                            if (i > 0) sb.append(',');
                                            sb.append(hosts.optString(i));
                                        }
                                        profile.bugHost = sb.toString();
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // outbound aneh: field dasar tetap terisi dari Server
            }
            // Bug yang sama persis alamat server = kosong (pakai alamat).
            if (profile.bugSni.equals(profile.address)) profile.bugSni = "";
            if (profile.bugHost.equals(profile.address)) profile.bugHost = "";
            return profile;
        }
    }

    /** Buat server manual baru dari profil (validasi dulu). */
    public static Server createManual(Profile profile) throws Exception {
        String error = profile.validate();
        if (error != null) throw new IllegalArgumentException(error);
        Server server = parse(profile.toLink());
        server.group = "";
        server.subId = "";
        server.pingMs = -1;
        server.manualEdited = false;
        return server;
    }

    /**
     * Terapkan hasil edit profil ke server lama: id dipertahankan
     * (pilihan terpilih tidak berubah), ping direset, tanda edit
     * manual menyala. Server dari subscription DILEPAS jadi manual
     * (group/subId dikosongkan) supaya perbarui subscription tidak
     * menimpa hasil edit diam-diam.
     */
    public static Server applyEdit(Server existing, Profile profile)
            throws Exception {
        String error = profile.validate();
        if (error != null) throw new IllegalArgumentException(error);
        Server edited = parse(profile.toLink());
        edited.id = existing.id;
        edited.pingMs = -1;
        edited.manualEdited = true;
        if (existing.subId != null && !existing.subId.isEmpty()) {
            edited.group = "";
            edited.subId = "";
        } else {
            edited.group = existing.group == null ? "" : existing.group;
            edited.subId = "";
        }
        return edited;
    }

    // ---------- subscription ----------
    /**
     * Parse isi subscription: base64 utuh (standar/url-safe, dengan atau
     * tanpa newline) atau teks polos link per baris. Baris kosong,
     * komentar (# atau //) dan link invalid dilewati. Konten kosong /
     * tanpa link valid -> list kosong, bukan exception.
     */
    public static List<Server> parseSubscription(String content, String subId,
                                                 String groupName) {
        List<Server> out = new ArrayList<>();
        if (content == null || content.trim().isEmpty()) return out;
        String text = content.trim();
        if (!text.contains("://")) {
            try {
                text = new String(decodeBase64(text), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return out;
            }
            if (!text.contains("://")) return out;
        }
        java.util.Set<String> seenIds = new java.util.HashSet<>();
        int index = 0;
        for (String rawLine : text.split("\\r?\\n")) {
            index++;
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                continue;
            }
            Server s;
            try {
                s = parse(line);
            } catch (Exception ignored) {
                continue; // link invalid/rusak: lewati, jangan gagalkan semua
            }
            s.subId = subId == null ? "" : subId;
            s.group = groupName == null ? "" : groupName;
            if (!seenIds.add(s.id)) s.id = s.id + "-" + index;
            seenIds.add(s.id);
            out.add(s);
        }
        return out;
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
                // Bug host (Host header) di grpc = authority.
                String authority = q.getOrDefault("host", "");
                if (!authority.isEmpty()) grpc.put("authority", authority);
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

    /**
     * Decode base64 standar maupun url-safe, dengan/tanpa padding dan
     * newline. Dinormalisasi dulu ke alfabet standar supaya perilaku
     * sama di Android dan stub JVM tes.
     */
    private static byte[] decodeBase64(String s) {
        String t = s.trim().replaceAll("\\s", "")
                .replace('-', '+').replace('_', '/');
        int rem = t.length() % 4;
        if (rem == 1) throw new IllegalArgumentException("Base64 tidak valid");
        if (rem > 0) {
            StringBuilder sb = new StringBuilder(t);
            for (int i = rem; i < 4; i++) sb.append('=');
            t = sb.toString();
        }
        return Base64.decode(t, Base64.DEFAULT);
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
                    // link asli; id, nama, group/subId/pingMs lama
                    // dipertahankan supaya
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
                                fresh.group = s.group;
                                fresh.subId = s.subId;
                                fresh.pingMs = s.pingMs;
                                fresh.manualEdited = s.manualEdited;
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

        public List<Subscription> subscriptions() {
            List<Subscription> out = new ArrayList<>();
            try {
                JSONArray arr = new JSONArray(prefs.getString("subscriptions", "[]"));
                for (int i = 0; i < arr.length(); i++) {
                    out.add(Subscription.fromJson(arr.getJSONObject(i)));
                }
            } catch (Exception ignored) {
            }
            return out;
        }

        public void saveSubscriptions(List<Subscription> subscriptions) {
            try {
                JSONArray arr = new JSONArray();
                if (subscriptions != null) {
                    for (Subscription s : subscriptions) arr.put(s.toJson());
                }
                prefs.edit().putString("subscriptions", arr.toString()).apply();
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
