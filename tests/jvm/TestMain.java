import com.lorong.vpn.LinkParser;
import com.lorong.vpn.LogDisplay;
import com.lorong.vpn.PingStats;
import com.lorong.vpn.QrCode;
import com.lorong.vpn.Socks5Ping;
import com.lorong.vpn.XrayConfig;
import org.json.JSONArray;
import org.json.JSONObject;
import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class TestMain {
    static final String VMESS_UUID = "11111111-2222-3333-4444-555555555555";
    static final String VLESS_UUID = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    static int checks = 0;

    static void check(boolean cond, String label) {
        checks++;
        if (!cond) throw new AssertionError("GAGAL: " + label);
        System.out.println("OK  " + label);
    }

    static String vmessLink() {
        JSONObject v = new JSONObject();
        v.put("v", "2"); v.put("ps", "dummy-vmess"); v.put("add", "203.0.113.10");
        v.put("port", "80"); v.put("id", VMESS_UUID); v.put("aid", "0");
        v.put("scy", "auto"); v.put("net", "ws"); v.put("type", "none");
        v.put("host", "bug.example.com"); v.put("path", "/upvmess");
        v.put("tls", "none"); v.put("sni", "");
        return "vmess://" + Base64.getEncoder().encodeToString(
                v.toString().getBytes(StandardCharsets.UTF_8));
    }

    static JSONObject proxyOf(String outboundJson) throws Exception {
        JSONObject cfg = new JSONObject(XrayConfig.build(outboundJson));
        JSONArray outs = cfg.getJSONArray("outbounds");
        for (int i = 0; i < outs.length(); i++) {
            JSONObject o = outs.getJSONObject(i);
            if ("proxy".equals(o.optString("tag"))) return o;
        }
        throw new AssertionError("outbound proxy tidak ada");
    }

    static JSONObject cfgOf(String outboundJson, XrayConfig.Options o) throws Exception {
        return new JSONObject(XrayConfig.build(outboundJson, o));
    }

    static JSONObject proxyIn(JSONObject cfg) throws Exception {
        JSONArray outs = cfg.getJSONArray("outbounds");
        for (int i = 0; i < outs.length(); i++) {
            JSONObject ob = outs.getJSONObject(i);
            if ("proxy".equals(ob.optString("tag"))) return ob;
        }
        throw new AssertionError("outbound proxy tidak ada");
    }

    static JSONObject firstServer(JSONObject proxy) throws Exception {
        return proxy.getJSONObject("settings").getJSONArray("servers").getJSONObject(0);
    }

    static void assertVnext(JSONObject proxy, String uuid, String addr, int port,
                            String label) throws Exception {
        JSONObject settings = proxy.getJSONObject("settings");
        check(!settings.has("address") && !settings.has("users"),
                label + ": settings tidak flat lagi");
        JSONObject vnext = settings.getJSONArray("vnext").getJSONObject(0);
        check(addr.equals(vnext.getString("address")), label + ": vnext.address=" + addr);
        check(vnext.getInt("port") == port, label + ": vnext.port=" + port);
        JSONObject user = vnext.getJSONArray("users").getJSONObject(0);
        check(uuid.equals(user.getString("id")),
                label + ": settings.vnext[0].users[0].id == UUID dummy");
    }

    static final class FakePrefs implements SharedPreferences {
        final Map<String, String> map = new HashMap<>();
        public String getString(String k, String d) { return map.getOrDefault(k, d); }
        public Editor edit() {
            return new Editor() {
                public Editor putString(String k, String v) { map.put(k, v); return this; }
                public void apply() {}
            };
        }
    }

    public static void main(String[] args) throws Exception {
        // --- VMess ---
        LinkParser.Server vm = LinkParser.parse(vmessLink());
        JSONObject vmProxy = proxyOf(vm.outboundJson);
        check("vmess".equals(vmProxy.getString("protocol")), "vmess: protocol");
        assertVnext(vmProxy, VMESS_UUID, "203.0.113.10", 80, "vmess");
        JSONObject vmUser = vmProxy.getJSONObject("settings").getJSONArray("vnext")
                .getJSONObject(0).getJSONArray("users").getJSONObject(0);
        check(vmUser.getInt("alterId") == 0, "vmess: user.alterId=0");
        check("auto".equals(vmUser.getString("security")), "vmess: user.security=auto");
        check("ws".equals(vmProxy.getJSONObject("streamSettings").getString("network")),
                "vmess: streamSettings.network=ws");

        // --- VLESS ---
        String vless = "vless://" + VLESS_UUID
                + "@198.51.100.20:443?encryption=none&security=reality&type=tcp"
                + "&flow=xtls-rprx-vision&sni=www.example.com&fp=chrome"
                + "&pbk=DUMMYKEY&sid=abcd#dummy-vless";
        LinkParser.Server vl = LinkParser.parse(vless);
        JSONObject vlProxy = proxyOf(vl.outboundJson);
        check("vless".equals(vlProxy.getString("protocol")), "vless: protocol");
        assertVnext(vlProxy, VLESS_UUID, "198.51.100.20", 443, "vless");
        JSONObject vlUser = vlProxy.getJSONObject("settings").getJSONArray("vnext")
                .getJSONObject(0).getJSONArray("users").getJSONObject(0);
        check("none".equals(vlUser.getString("encryption")), "vless: user.encryption=none");
        check("xtls-rprx-vision".equals(vlUser.getString("flow")), "vless: user.flow");

        // --- Migrasi data lama: outbound flat v1.0.1 -> vnext, id/nama utuh ---
        JSONObject oldSettings = new JSONObject()
                .put("address", "203.0.113.10").put("port", 80)
                .put("users", new JSONArray().put(new JSONObject().put("id", VMESS_UUID)));
        JSONObject oldOutbound = new JSONObject().put("tag", "proxy")
                .put("protocol", "vmess").put("settings", oldSettings);
        JSONArray stored = new JSONArray();
        stored.put(new JSONObject().put("id", "12345").put("name", "nnata-dummy")
                .put("protocol", "vmess").put("address", "203.0.113.10").put("port", 80)
                .put("link", vmessLink()).put("outbound", oldOutbound.toString())
                .put("group", "Grup Dummy").put("subId", "sub-dummy")
                .put("pingMs", 123L));
        stored.put(new JSONObject().put("id", "999").put("name", "rusak")
                .put("protocol", "vmess").put("address", "x").put("port", 1)
                .put("link", "vmess://bukan-base64-valid!!!").put("outbound", "{}"));
        FakePrefs prefs = new FakePrefs();
        prefs.map.put("servers", stored.toString());
        Context ctx = new Context() {
            @Override public SharedPreferences getSharedPreferences(String n, int m) {
                return prefs;
            }
        };
        List<LinkParser.Server> list = new LinkParser.Store(ctx).list();
        check(list.size() == 2, "migrasi: 2 server tetap ada (yang rusak tidak hilang)");
        check("12345".equals(list.get(0).id), "migrasi: id lama dipertahankan");
        check("nnata-dummy".equals(list.get(0).name), "migrasi: nama lama dipertahankan");
        assertVnext(proxyOf(list.get(0).outboundJson), VMESS_UUID, "203.0.113.10", 80,
                "migrasi");
        check("Grup Dummy".equals(list.get(0).group)
                        && "sub-dummy".equals(list.get(0).subId)
                        && list.get(0).pingMs == 123L,
                "migrasi: group/subId/pingMs lama dipertahankan");
        check("rusak".equals(list.get(1).name) && "{}".equals(list.get(1).outboundJson),
                "migrasi: server link rusak dibiarkan apa adanya");
        check("".equals(list.get(1).group) && "".equals(list.get(1).subId)
                        && list.get(1).pingMs == -1L,
                "migrasi: data lama tanpa group/subId/pingMs -> default");
        // hasil migrasi tersimpan balik ke prefs
        JSONArray saved = new JSONArray(prefs.map.get("servers"));
        check(saved.getJSONObject(0).getString("outbound").contains("\"vnext\""),
                "migrasi: outbound baru tersimpan ke SharedPreferences");

        // --- Trojan ---
        String trojan = "trojan://dummy-pass@203.0.113.30:443?security=tls&type=ws"
                + "&host=cdn.example.com&path=%2Ftrojan&sni=cdn.example.com"
                + "&allowInsecure=1&fp=chrome&alpn=h2#dummy-trojan";
        LinkParser.Server tj = LinkParser.parse(trojan);
        JSONObject tjProxy = proxyOf(tj.outboundJson);
        check("trojan".equals(tjProxy.getString("protocol")), "trojan: protocol");
        check("dummy-trojan".equals(tj.name), "trojan: nama dari fragment");
        JSONObject tjServer = firstServer(tjProxy);
        check("203.0.113.30".equals(tjServer.getString("address")),
                "trojan: servers[0].address");
        check(tjServer.getInt("port") == 443, "trojan: servers[0].port");
        check("dummy-pass".equals(tjServer.getString("password")),
                "trojan: servers[0].password");
        check(tjServer.getInt("level") == 8, "trojan: servers[0].level=8");
        JSONObject tjStream = tjProxy.getJSONObject("streamSettings");
        check("ws".equals(tjStream.getString("network")), "trojan: stream network=ws");
        check("tls".equals(tjStream.getString("security")), "trojan: stream security=tls");
        check("/trojan".equals(tjStream.getJSONObject("wsSettings").getString("path")),
                "trojan: wsSettings.path");
        check("cdn.example.com".equals(
                        tjStream.getJSONObject("tlsSettings").getString("serverName")),
                "trojan: tlsSettings.serverName dari sni");
        check(tjStream.getJSONObject("tlsSettings").getBoolean("allowInsecure"),
                "trojan: tlsSettings.allowInsecure=1");
        // default security tls bila tidak ada di query
        LinkParser.Server tjDefault = LinkParser.parse(
                "trojan://dummy-pass@203.0.113.31:443#tj-default");
        check("tls".equals(new JSONObject(tjDefault.outboundJson)
                        .getJSONObject("streamSettings").getString("security")),
                "trojan: security default tls");

        // --- Shadowsocks SIP002 (base64 url-safe tanpa padding) ---
        String ssUserinfo = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "aes-256-gcm:dummy-ss-pass".getBytes(StandardCharsets.UTF_8));
        String ssSip002 = "ss://" + ssUserinfo + "@198.51.100.40:8388#dummy-ss";
        LinkParser.Server ss = LinkParser.parse(ssSip002);
        JSONObject ssProxy = proxyOf(ss.outboundJson);
        check("shadowsocks".equals(ssProxy.getString("protocol")), "ss: protocol");
        JSONObject ssServer = firstServer(ssProxy);
        check("198.51.100.40".equals(ssServer.getString("address")),
                "ss SIP002: servers[0].address");
        check(ssServer.getInt("port") == 8388, "ss SIP002: servers[0].port");
        check("aes-256-gcm".equals(ssServer.getString("method")),
                "ss SIP002: servers[0].method");
        check("dummy-ss-pass".equals(ssServer.getString("password")),
                "ss SIP002: servers[0].password");
        check(ssServer.getInt("level") == 8, "ss SIP002: servers[0].level=8");
        JSONObject ssStream = ssProxy.getJSONObject("streamSettings");
        check("tcp".equals(ssStream.getString("network"))
                        && "none".equals(ssStream.getString("security")),
                "ss: streamSettings tcp/none");

        // --- Shadowsocks userinfo polos, password URL-encoded ---
        LinkParser.Server ssPlain = LinkParser.parse(
                "ss://aes-128-gcm:p%40ss%3Aword@198.51.100.41:8389#ss-plain");
        JSONObject ssPlainServer = firstServer(proxyOf(ssPlain.outboundJson));
        check("aes-128-gcm".equals(ssPlainServer.getString("method")),
                "ss polos: method");
        check("p@ss:word".equals(ssPlainServer.getString("password")),
                "ss polos: password URL-encoded ter-decode");

        // --- Shadowsocks legacy ss://base64(method:password@host:port) ---
        String ssLegacy = "ss://" + Base64.getEncoder().encodeToString(
                "chacha20-ietf-poly1305:dummy-legacy@203.0.113.50:8390"
                        .getBytes(StandardCharsets.UTF_8)) + "#ss-legacy";
        LinkParser.Server ssLeg = LinkParser.parse(ssLegacy);
        JSONObject ssLegServer = firstServer(proxyOf(ssLeg.outboundJson));
        check("chacha20-ietf-poly1305".equals(ssLegServer.getString("method")),
                "ss legacy: method");
        check("dummy-legacy".equals(ssLegServer.getString("password")),
                "ss legacy: password");
        check("203.0.113.50".equals(ssLegServer.getString("address"))
                        && ssLegServer.getInt("port") == 8390,
                "ss legacy: address/port");

        // --- Shadowsocks plugin ditolak jujur ---
        boolean pluginDitolak = false;
        try {
            LinkParser.parse("ss://" + ssUserinfo
                    + "@198.51.100.40:8388/?plugin=obfs-local%3Bobfs%3Dhttp#ss-plugin");
        } catch (IllegalArgumentException e) {
            pluginDitolak = "plugin Shadowsocks belum didukung".equals(e.getMessage());
        }
        check(pluginDitolak, "ss: ?plugin= ditolak 'plugin Shadowsocks belum didukung'");

        // --- parseSubscription: teks polos campuran 4 protokol ---
        String plainSub = "# komentar dummy\n"
                + "\n"
                + vless + "\n"
                + vmessLink() + "\n"
                + trojan + "\n"
                + ssSip002 + "\n"
                + "bukan-link-sama-sekali\n"
                + "vless://rusak-tanpa-alamat\n"
                + "// komentar lain\n";
        List<LinkParser.Server> subPlain =
                LinkParser.parseSubscription(plainSub, "sub-1", "Grup Satu");
        check(subPlain.size() == 4,
                "subscription polos: 4 server valid, invalid/komentar dilewati");
        check("vless".equals(subPlain.get(0).protocol)
                        && "vmess".equals(subPlain.get(1).protocol)
                        && "trojan".equals(subPlain.get(2).protocol)
                        && "shadowsocks".equals(subPlain.get(3).protocol),
                "subscription polos: 4 protokol urut");
        boolean semuaBergrup = true;
        for (LinkParser.Server s : subPlain) {
            semuaBergrup &= "sub-1".equals(s.subId) && "Grup Satu".equals(s.group);
        }
        check(semuaBergrup, "subscription polos: subId+group terisi semua");

        // --- parseSubscription: base64 utuh (standar ber-newline + url-safe) ---
        String b64Sub = Base64.getMimeEncoder().encodeToString(
                plainSub.getBytes(StandardCharsets.UTF_8));
        List<LinkParser.Server> subB64 =
                LinkParser.parseSubscription(b64Sub, "sub-2", "Grup Dua");
        check(subB64.size() == 4, "subscription base64 standar: 4 server");
        check("sub-2".equals(subB64.get(0).subId)
                        && "Grup Dua".equals(subB64.get(0).group),
                "subscription base64: subId+group terisi");
        String b64UrlSub = Base64.getUrlEncoder().withoutPadding().encodeToString(
                plainSub.getBytes(StandardCharsets.UTF_8));
        check(LinkParser.parseSubscription(b64UrlSub, "sub-3", "Grup Tiga").size() == 4,
                "subscription base64 url-safe tanpa padding: 4 server");
        check(LinkParser.parseSubscription("", "x", "y").isEmpty(),
                "subscription kosong -> list kosong");
        check(LinkParser.parseSubscription("!!!bukan apa-apa!!!", "x", "y").isEmpty(),
                "subscription sampah -> list kosong, bukan exception");

        // --- Store: subscriptions + roundtrip group/subId/pingMs ---
        LinkParser.Store store = new LinkParser.Store(ctx);
        check(store.subscriptions().isEmpty(), "store: subscriptions awal kosong");
        LinkParser.Subscription sub = new LinkParser.Subscription();
        sub.id = "sub-1"; sub.name = "Grup Satu";
        sub.url = "https://example.com/sub-dummy"; sub.updatedAt = 1700000000000L;
        store.saveSubscriptions(Collections.singletonList(sub));
        List<LinkParser.Subscription> loadedSubs = store.subscriptions();
        check(loadedSubs.size() == 1 && "sub-1".equals(loadedSubs.get(0).id)
                        && "Grup Satu".equals(loadedSubs.get(0).name)
                        && "https://example.com/sub-dummy".equals(loadedSubs.get(0).url)
                        && loadedSubs.get(0).updatedAt == 1700000000000L,
                "store: subscriptions tersimpan + termuat utuh");
        tj.group = "Grup Satu"; tj.subId = "sub-1"; tj.pingMs = 87L;
        store.saveAll(Collections.singletonList(tj));
        List<LinkParser.Server> roundtrip = store.list();
        check(roundtrip.size() == 1 && "Grup Satu".equals(roundtrip.get(0).group)
                        && "sub-1".equals(roundtrip.get(0).subId)
                        && roundtrip.get(0).pingMs == 87L,
                "store: group/subId/pingMs roundtrip saveAll->list");

        // --- XrayConfig routing/mux/dns ---
        JSONObject cfgGlobal = new JSONObject(XrayConfig.build(vl.outboundJson));
        JSONObject routingGlobal = cfgGlobal.getJSONObject("routing");
        check("AsIs".equals(routingGlobal.getString("domainStrategy"))
                        && routingGlobal.getJSONArray("rules").length() == 0,
                "routing global (default): AsIs + rules kosong, sama v1.0.2");
        check("1.1.1.1".equals(cfgGlobal.getJSONObject("dns")
                        .getJSONArray("servers").getString(0))
                        && "8.8.8.8".equals(cfgGlobal.getJSONObject("dns")
                        .getJSONArray("servers").getString(1)),
                "dns default: 1.1.1.1 + 8.8.8.8");
        check(!proxyIn(cfgGlobal).getJSONObject("mux").getBoolean("enabled"),
                "mux default: enabled=false");
        // v1.3.1: inbound SOCKS lokal tanpa sniffing (Tes Ping
        // lewat tunnel tidak kirim payload; sniffing TLS bikin
        // angka kegedean), inbound TUN tetap sniffing.
        JSONArray inbounds = cfgGlobal.getJSONArray("inbounds");
        JSONObject socksIn = null;
        JSONObject tunIn = null;
        for (int i = 0; i < inbounds.length(); i++) {
            JSONObject in = inbounds.getJSONObject(i);
            if ("socks".equals(in.optString("tag"))) socksIn = in;
            if ("tun".equals(in.optString("tag"))) tunIn = in;
        }
        check(socksIn != null && !socksIn.has("sniffing")
                        && socksIn.getInt("port") == XrayConfig.SOCKS_PORT,
                "inbound socks: port 10808, tanpa sniffing");
        check(tunIn != null && tunIn.has("sniffing")
                        && tunIn.getJSONObject("sniffing")
                                .getBoolean("enabled"),
                "inbound tun: sniffing tetap aktif");

        XrayConfig.Options optDirect = new XrayConfig.Options();
        optDirect.routingMode = "direct";
        JSONArray directRules = cfgOf(vl.outboundJson, optDirect)
                .getJSONObject("routing").getJSONArray("rules");
        // v1.3.1: inbound SOCKS lokal (cek IP + Tes Ping lewat
        // tunnel) tetap lewat proxy walau mode direct, rule-nya
        // sebelum rule direct umum.
        check(directRules.length() == 2
                        && "socks".equals(directRules.getJSONObject(0)
                                .getJSONArray("inboundTag").getString(0))
                        && "proxy".equals(
                                directRules.getJSONObject(0).getString("outboundTag")),
                "routing direct: rule[0] inbound socks -> proxy");
        check("field".equals(directRules.getJSONObject(1).getString("type"))
                        && "tcp,udp".equals(directRules.getJSONObject(1).getString("network"))
                        && "direct".equals(
                                directRules.getJSONObject(1).getString("outboundTag")),
                "routing direct: rule[1] tcp,udp -> direct");

        XrayConfig.Options optRule = new XrayConfig.Options();
        optRule.routingMode = "rule";
        JSONObject routingRule = cfgOf(vl.outboundJson, optRule).getJSONObject("routing");
        JSONArray ruleRules = routingRule.getJSONArray("rules");
        check("IPIfNonMatch".equals(routingRule.getString("domainStrategy")),
                "routing rule: domainStrategy IPIfNonMatch");
        check(ruleRules.length() == 2, "routing rule: 2 rules (geosite:id tidak ada di geosite.dat bawaan)");
        check("geosite:category-ads-all".equals(ruleRules.getJSONObject(0)
                        .getJSONArray("domain").getString(0))
                        && "block".equals(ruleRules.getJSONObject(0).getString("outboundTag")),
                "routing rule[0]: geosite:category-ads-all -> block");
        check("geoip:private".equals(ruleRules.getJSONObject(1)
                        .getJSONArray("ip").getString(0))
                        && "geoip:id".equals(ruleRules.getJSONObject(1)
                        .getJSONArray("ip").getString(1))
                        && "direct".equals(ruleRules.getJSONObject(1).getString("outboundTag")),
                "routing rule[1]: geoip:private+geoip:id -> direct");
        XrayConfig.Options optAneh = new XrayConfig.Options();
        optAneh.routingMode = "mode-ngawur";
        JSONObject routingAneh = cfgOf(vl.outboundJson, optAneh).getJSONObject("routing");
        check("AsIs".equals(routingAneh.getString("domainStrategy"))
                        && routingAneh.getJSONArray("rules").length() == 0,
                "routing mode tidak dikenal -> global");

        XrayConfig.Options optMuxDns = new XrayConfig.Options();
        optMuxDns.mux = true;
        optMuxDns.dnsServers = Arrays.asList("9.9.9.9", "149.112.112.112");
        JSONObject cfgMuxDns = cfgOf(vl.outboundJson, optMuxDns);
        JSONObject muxOn = proxyIn(cfgMuxDns).getJSONObject("mux");
        check(muxOn.getBoolean("enabled") && muxOn.getInt("concurrency") == 8,
                "mux on: enabled=true concurrency=8");
        JSONArray dnsCustom = cfgMuxDns.getJSONObject("dns").getJSONArray("servers");
        check(dnsCustom.length() == 2 && "9.9.9.9".equals(dnsCustom.getString(0))
                        && "149.112.112.112".equals(dnsCustom.getString(1)),
                "dns custom: menggantikan daftar default");

        // --- Edit profil: ganti port 4 protokol, link parse-ulang konsisten ---
        LinkParser.Server[] editSeeds = {vm, vl, tj, ss};
        int[] newPorts = {8080, 8443, 9443, 18388};
        String[] editLabels = {"vmess", "vless", "trojan", "ss"};
        for (int i = 0; i < editSeeds.length; i++) {
            LinkParser.Profile prof = LinkParser.Profile.fromServer(editSeeds[i]);
            prof.port = newPorts[i];
            LinkParser.Server edited = LinkParser.applyEdit(editSeeds[i], prof);
            check(edited.port == newPorts[i],
                    "edit port " + editLabels[i] + ": server.port baru");
            check(edited.id.equals(editSeeds[i].id)
                            && edited.pingMs == -1 && edited.manualEdited,
                    "edit port " + editLabels[i]
                            + ": id utuh, ping reset, tanda edit manual");
            LinkParser.Server reparsed = LinkParser.parse(edited.link);
            check(reparsed.port == newPorts[i]
                            && reparsed.outboundJson.equals(edited.outboundJson),
                    "edit port " + editLabels[i]
                            + ": link hasil edit parse-ulang = outbound sama");
            JSONObject out = new JSONObject(edited.outboundJson);
            JSONObject st = out.getJSONObject("settings");
            int outboundPort = st.has("vnext")
                    ? st.getJSONArray("vnext").getJSONObject(0).getInt("port")
                    : st.getJSONArray("servers").getJSONObject(0).getInt("port");
            check(outboundPort == newPorts[i],
                    "edit port " + editLabels[i] + ": outbound port baru");
        }

        // --- Bug host: SNI dan Host header terpisah (vless ws+tls) ---
        LinkParser.Profile bugProf = new LinkParser.Profile();
        bugProf.protocol = "vless";
        bugProf.name = "dummy-bug";
        bugProf.address = "198.51.100.60";
        bugProf.port = 443;
        bugProf.credential = VLESS_UUID;
        bugProf.transport = "ws";
        bugProf.path = "/bugpath";
        bugProf.security = "tls";
        bugProf.bugSni = "sni.bug.example.com";
        bugProf.bugHost = "host.bug.example.com";
        LinkParser.Server bugServer = LinkParser.createManual(bugProf);
        JSONObject bugStream = new JSONObject(bugServer.outboundJson)
                .getJSONObject("streamSettings");
        check("sni.bug.example.com".equals(bugStream
                        .getJSONObject("tlsSettings").getString("serverName")),
                "bug: SNI masuk tlsSettings.serverName");
        check("host.bug.example.com".equals(bugStream
                        .getJSONObject("wsSettings").getJSONObject("headers")
                        .getString("Host")),
                "bug: Host header masuk wsSettings.headers.Host");
        LinkParser.Profile bugBack = LinkParser.Profile.fromServer(bugServer);
        check("sni.bug.example.com".equals(bugBack.bugSni)
                        && "host.bug.example.com".equals(bugBack.bugHost),
                "bug: profil dibaca balik SNI/Host tetap terpisah");

        // Bug kosong = alamat server, tidak ada field kosong.
        bugProf.bugSni = "";
        bugProf.bugHost = "";
        LinkParser.Server bugEmpty = LinkParser.createManual(bugProf);
        JSONObject emptyStream = new JSONObject(bugEmpty.outboundJson)
                .getJSONObject("streamSettings");
        check("198.51.100.60".equals(emptyStream
                        .getJSONObject("tlsSettings").getString("serverName")),
                "bug kosong: serverName = alamat server");
        check("198.51.100.60".equals(emptyStream
                        .getJSONObject("wsSettings").getJSONObject("headers")
                        .getString("Host")),
                "bug kosong: Host header = alamat server");
        check(!bugEmpty.outboundJson.contains("\"\"")
                        && !bugEmpty.link.contains("sni=&")
                        && !bugEmpty.link.contains("host=&"),
                "bug kosong: tidak ada field kosong di outbound/link");
        LinkParser.Profile emptyBack = LinkParser.Profile.fromServer(bugEmpty);
        check(emptyBack.bugSni.isEmpty() && emptyBack.bugHost.isEmpty(),
                "bug kosong: dibaca balik tetap kosong di formulir");

        // Reality: bug SNI masuk realitySettings.serverName.
        LinkParser.Profile realityProf = LinkParser.Profile.fromServer(vl);
        realityProf.bugSni = "reality.bug.example.com";
        LinkParser.Server realityEdited = LinkParser.applyEdit(vl, realityProf);
        JSONObject realityStream = new JSONObject(realityEdited.outboundJson)
                .getJSONObject("streamSettings");
        check("reality.bug.example.com".equals(realityStream
                        .getJSONObject("realitySettings").getString("serverName")),
                "bug: SNI masuk realitySettings.serverName");

        // grpc: bug Host masuk authority; httpupgrade/xhttp masuk host.
        for (String transport : new String[]{"grpc", "httpupgrade", "xhttp"}) {
            LinkParser.Profile tp = new LinkParser.Profile();
            tp.protocol = "vless";
            tp.name = "dummy-" + transport;
            tp.address = "198.51.100.61";
            tp.port = 443;
            tp.credential = VLESS_UUID;
            tp.transport = transport;
            tp.serviceName = "svc";
            tp.path = "/p";
            tp.security = "tls";
            tp.bugSni = "sni.example.com";
            tp.bugHost = "host.example.com";
            JSONObject stream = new JSONObject(
                    LinkParser.createManual(tp).outboundJson)
                    .getJSONObject("streamSettings");
            String hostValue;
            if (transport.equals("grpc")) {
                hostValue = stream.getJSONObject("grpcSettings")
                        .optString("authority");
            } else {
                hostValue = stream.getJSONObject(transport + "Settings")
                        .optString("host");
            }
            check("host.example.com".equals(hostValue),
                    "bug: Host " + transport + " masuk "
                            + (transport.equals("grpc") ? "authority" : "host"));
        }

        // --- Validasi profil ---
        check(LinkParser.Profile.parsePort("8080") == 8080,
                "validasi: port \"8080\" diterima");
        for (String badPort : new String[]{"abc", "0", "65536", "", "80.5"}) {
            boolean rejected = false;
            try {
                LinkParser.Profile.parsePort(badPort);
            } catch (IllegalArgumentException e) {
                rejected = e.getMessage().contains("Port harus angka 1-65535");
            }
            check(rejected, "validasi: port \"" + badPort + "\" ditolak jelas");
        }
        LinkParser.Profile invalid = LinkParser.Profile.fromServer(vl);
        invalid.credential = "bukan-uuid";
        check(invalid.validate() != null
                        && invalid.validate().contains("UUID"),
                "validasi: UUID salah ditolak");
        invalid = LinkParser.Profile.fromServer(vl);
        invalid.address = "  ";
        check(invalid.validate() != null
                        && invalid.validate().contains("Alamat"),
                "validasi: alamat kosong ditolak");
        invalid = LinkParser.Profile.fromServer(vm);
        invalid.port = 70000;
        check(invalid.validate() != null
                        && invalid.validate().contains("Port"),
                "validasi: port di luar 1-65535 ditolak");
        invalid = LinkParser.Profile.fromServer(vm);
        invalid.security = "none";
        invalid.bugSni = "sni.example.com";
        check(invalid.validate() != null
                        && invalid.validate().contains("Bug host (SNI)"),
                "validasi: bug SNI tanpa TLS/Reality ditolak jelas");
        boolean createRejected = false;
        try {
            LinkParser.createManual(invalid);
        } catch (IllegalArgumentException e) {
            createRejected = true;
        }
        check(createRejected, "validasi: createManual menolak profil invalid");

        // --- Tambah profil manual 4 protokol ---
        String[][] manualSeeds = {
                {"vless", VLESS_UUID}, {"vmess", VMESS_UUID},
                {"trojan", "dummy-pass"}, {"shadowsocks", "dummy-pass"}};
        for (String[] seed : manualSeeds) {
            LinkParser.Profile mp = new LinkParser.Profile();
            mp.protocol = seed[0];
            mp.name = "manual-" + seed[0];
            mp.address = "203.0.113.70";
            mp.port = seed[0].equals("shadowsocks") ? 8388 : 443;
            mp.credential = seed[1];
            if (!seed[0].equals("shadowsocks")) {
                mp.transport = "ws";
                mp.path = "/manual";
                mp.security = "tls";
                mp.bugSni = "sni.example.com";
                mp.bugHost = "host.example.com";
            }
            LinkParser.Server manual = LinkParser.createManual(mp);
            check(seed[0].equals(manual.protocol)
                            && manual.group.isEmpty() && manual.subId.isEmpty()
                            && !manual.manualEdited,
                    "tambah manual " + seed[0] + ": profil valid, manual murni");
            check(LinkParser.parse(manual.link).outboundJson
                            .equals(manual.outboundJson),
                    "tambah manual " + seed[0] + ": link parse-ulang konsisten");
        }

        // --- Edit server subscription -> lepas jadi manual bertanda ---
        LinkParser.Server subServer = LinkParser.parse(trojan);
        subServer.group = "Grup Satu";
        subServer.subId = "sub-1";
        subServer.pingMs = 55;
        String subServerId = subServer.id;
        LinkParser.Profile subProf = LinkParser.Profile.fromServer(subServer);
        subProf.port = 8443;
        LinkParser.Server detached = LinkParser.applyEdit(subServer, subProf);
        check(detached.id.equals(subServerId)
                        && detached.group.isEmpty() && detached.subId.isEmpty()
                        && detached.manualEdited && detached.pingMs == -1,
                "edit subscription: jadi manual, grup dilepas, tanda edit, "
                        + "id utuh, ping reset");
        // manualEdited roundtrip penyimpanan
        store.saveAll(Collections.singletonList(detached));
        check(store.list().get(0).manualEdited,
                "store: manualEdited roundtrip saveAll->list");

        // --- Tes Ping: statistik rata-rata/min/maks/jitter ---
        PingStats.Stats full = PingStats.compute(
                new long[]{80, 90, 85, 95, 85});
        check(full.valid == 5 && full.total == 5 && full.hasAverage,
                "ping stats: 5/5 valid");
        check(full.average == 87, "ping stats: rata-rata 87");
        check(full.min == 80 && full.max == 95,
                "ping stats: min 80 maks 95");
        // jitter: |90-80|+|85-90|+|95-85|+|85-95| = 10+5+10+10=35/4=8.75->9
        check(full.jitter == 9, "ping stats: jitter 9");
        check("rata-rata 87 ms • min 80 • maks 95 • jitter 9 ms"
                        .equals(PingStats.format(full)
                                .substring(0, PingStats.format(full)
                                        .indexOf(" • 5/5"))),
                "ping stats: format ringkasan");
        check(PingStats.format(full).endsWith("5/5 berhasil"),
                "ping stats: format menyebut 5/5 berhasil");

        // Sampel gagal di tengah: dilewati, bukan 0 ms.
        PingStats.Stats partial = PingStats.compute(
                new long[]{80, -2, 100, -2, 90});
        check(partial.valid == 3 && partial.total == 5,
                "ping stats sebagian gagal: 3/5 valid");
        check(partial.average == 90 && partial.min == 80
                        && partial.max == 100,
                "ping stats sebagian gagal: rata-rata dari yang valid saja");
        // jitter antar valid berurutan: |100-80|+|90-100| = 30/2 = 15
        check(partial.jitter == 15,
                "ping stats sebagian gagal: jitter lewati sampel gagal");
        check(PingStats.format(partial).contains("3/5 berhasil"),
                "ping stats sebagian gagal: format 3/5 berhasil");
        check("#1 80 ms • #2 gagal • #3 100 ms".equals(
                        PingStats.shotsLabel(
                                new long[]{80, -2, 100, -2, 90}, 3)),
                "ping stats: rincian per tembakan + gagal, sebagian saja");

        // Semua gagal: tidak ada rata-rata, tidak pernah 0.
        PingStats.Stats allFail = PingStats.compute(
                new long[]{-2, -2, -2, -2, -2});
        check(!allFail.hasAverage && allFail.valid == 0
                        && allFail.average == -1,
                "ping stats semua gagal: tidak ada rata-rata");
        check("gagal semua • 0/5 berhasil".equals(
                        PingStats.format(allFail)),
                "ping stats semua gagal: format jujur tanpa 0 ms");

        // Satu sampel valid + kosong.
        PingStats.Stats one = PingStats.compute(new long[]{-2, 42, -2});
        check(one.hasAverage && one.average == 42 && one.min == 42
                        && one.max == 42 && one.jitter == 0,
                "ping stats satu valid: rata-rata=min=maks, jitter 0");
        PingStats.Stats empty = PingStats.compute(new long[0]);
        check(!empty.hasAverage && empty.total == 0
                        && "gagal semua • 0/0 berhasil".equals(
                                PingStats.format(empty)),
                "ping stats kosong: tidak ada rata-rata");
        check(PingStats.compute(null).total == 0,
                "ping stats null: aman, total 0");
        check("".equals(PingStats.shotsLabel(new long[]{80}, 0)),
                "ping stats: 0 tembakan -> rincian kosong");

        // --- Tes Ping: label jalur jujur ---
        check("Ping langsung".equals(PingStats.directLabel()),
                "label jalur: Ping langsung");
        check(PingStats.directHint("203.0.113.10", 443)
                        .contains("203.0.113.10:443")
                        && PingStats.directHint("203.0.113.10", 443)
                                .contains("tanpa tunnel")
                        && PingStats.directHint("203.0.113.10", 443)
                                .contains("bukan ICMP"),
                "label jalur: hint langsung TCP bukan ICMP");
        check("Lewat tunnel".equals(PingStats.tunnelLabel(true)),
                "label jalur: tersambung -> Lewat tunnel");
        check("Lewat tunnel: sambungkan dulu".equals(
                        PingStats.tunnelLabel(false)),
                "label jalur: putus -> sambungkan dulu, bukan angka");
        check(PingStats.tunnelHint(true).contains("1.1.1.1:443")
                        && PingStats.tunnelHint(true).contains("via server")
                        && PingStats.tunnelHint(true).contains("bukan ICMP"),
                "label jalur: hint tunnel target 1.1.1.1:443 via server");
        check(PingStats.tunnelHint(false).startsWith("Sambungkan dulu")
                        && PingStats.tunnelHint(false).contains("1.1.1.1:443"),
                "label jalur: hint putus sambungkan dulu");

        // --- Tes Ping lewat tunnel: handshake SOCKS5 in-memory ---
        // VM build mencegat TCP Java (connect localhost dijawab
        // pihak lain, accept() tidak pernah jalan), jadi handshake
        // dites di atas stream in-memory: byte yang ditulis +
        // parse balasan. Ini BUKAN bukti melawan Xray core asli
        // di HP; itu butuh tes perangkat.
        java.io.ByteArrayOutputStream written =
                new java.io.ByteArrayOutputStream();
        java.io.ByteArrayInputStream replies =
                new java.io.ByteArrayInputStream(new byte[]{
                        0x05, 0x00, // metode no-auth diterima
                        0x05, 0x00, 0x00, 0x01, 1, 1, 1, 1,
                        0x01, (byte) 0xBB}); // CONNECT sukses 1.1.1.1:443
        boolean handshakeOk = true;
        try {
            Socks5Ping.handshake(replies, written,
                    Socks5Ping.TARGET_HOST, Socks5Ping.TARGET_PORT);
        } catch (Exception e) {
            handshakeOk = false;
        }
        check(handshakeOk, "socks5 ping: handshake in-memory berhasil");
        byte[] sent = written.toByteArray();
        check(sent.length == 13
                        && sent[0] == 0x05 && sent[1] == 0x01
                        && sent[2] == 0x00
                        && sent[3] == 0x05 && sent[4] == 0x01
                        && sent[5] == 0x00 && sent[6] == 0x01
                        && sent[7] == 1 && sent[8] == 1
                        && sent[9] == 1 && sent[10] == 1
                        && (sent[11] & 0xFF) == 0x01
                        && (sent[12] & 0xFF) == 0xBB,
                "socks5 ping: greeting + CONNECT 1.1.1.1:443 byte persis");

        // CONNECT ditolak (REP=5) -> exception, measureMs jadi -2.
        boolean rejected = false;
        try {
            Socks5Ping.handshake(new java.io.ByteArrayInputStream(
                            new byte[]{0x05, 0x00,
                                    0x05, 0x05, 0x00, 0x01,
                                    0, 0, 0, 0, 0, 0}),
                    new java.io.ByteArrayOutputStream(),
                    Socks5Ping.TARGET_HOST, Socks5Ping.TARGET_PORT);
        } catch (java.io.IOException e) {
            rejected = e.getMessage().contains("REP=5");
        }
        check(rejected, "socks5 ping: CONNECT ditolak REP=5 terdeteksi");

        // Metode auth ditolak (0xFF) -> exception.
        boolean authRejected = false;
        try {
            Socks5Ping.handshake(new java.io.ByteArrayInputStream(
                            new byte[]{0x05, (byte) 0xFF}),
                    new java.io.ByteArrayOutputStream(),
                    Socks5Ping.TARGET_HOST, Socks5Ping.TARGET_PORT);
        } catch (java.io.IOException e) {
            authRejected = true;
        }
        check(authRejected, "socks5 ping: no-auth ditolak terdeteksi");

        // Balasan terpotong -> exception, bukan sukses palsu.
        boolean truncated = false;
        try {
            Socks5Ping.handshake(new java.io.ByteArrayInputStream(
                            new byte[]{0x05, 0x00, 0x05, 0x00}),
                    new java.io.ByteArrayOutputStream(),
                    Socks5Ping.TARGET_HOST, Socks5Ping.TARGET_PORT);
        } catch (java.io.IOException e) {
            truncated = true;
        }
        check(truncated, "socks5 ping: balasan terpotong terdeteksi");

        // Balasan ATYP domain + IPv6 tetap ter-parse.
        for (byte[] reply : new byte[][]{
                {0x05, 0x00, 0x05, 0x00, 0x00, 0x03, 0x03,
                        'a', 'b', 'c', 0x01, (byte) 0xBB},
                {0x05, 0x00, 0x05, 0x00, 0x00, 0x04,
                        0, 0, 0, 0, 0, 0, 0, 0,
                        0, 0, 0, 0, 0, 0, 0, 1,
                        0x01, (byte) 0xBB}}) {
            boolean atypOk = true;
            try {
                Socks5Ping.handshake(
                        new java.io.ByteArrayInputStream(reply),
                        new java.io.ByteArrayOutputStream(),
                        Socks5Ping.TARGET_HOST, Socks5Ping.TARGET_PORT);
            } catch (Exception e) {
                atypOk = false;
            }
            check(atypOk, "socks5 ping: balasan ATYP "
                    + (reply[5] & 0xFF) + " ter-parse");
        }

        // --- QR link profil (QrCode, encoder tulisan sendiri) ---
        check(QrCode.capacityBytes(1) == 14, "qr: kapasitas v1-M 14 byte");
        check(QrCode.capacityBytes(10) == 213, "qr: kapasitas v10-M 213 byte");
        check(QrCode.capacityBytes(20) == 666, "qr: kapasitas v20-M 666 byte");
        check(QrCode.capacityBytes(40) == 2331, "qr: kapasitas v40-M 2331 byte");
        QrCode.Result qrShort = QrCode.encode("ss://dummy@203.0.113.10:8388#dummy");
        check(qrShort.version == 3 && qrShort.size == 29,
                "qr: link pendek versi 3 ukuran 29");
        check(qrShort.modules[0][0] && qrShort.modules[0][6]
                && qrShort.modules[6][0] && !qrShort.modules[1][1]
                && qrShort.modules[3][3],
                "qr: pola finder kiri atas benar");
        check(qrShort.modules[qrShort.size - 8][8],
                "qr: modul gelap selalu ada");
        StringBuilder longLink = new StringBuilder("vmess://");
        while (longLink.length() < 400) longLink.append("Ab3-_xYz09");
        QrCode.Result qrLong = QrCode.encode(longLink.substring(0, 400));
        check(qrLong.size == qrLong.version * 4 + 17 && qrLong.version >= 14,
                "qr: link 400 byte naik versi, ukuran konsisten");
        QrCode.Result qrAgain = QrCode.encode("ss://dummy@203.0.113.10:8388#dummy");
        boolean deterministic = qrAgain.mask == qrShort.mask;
        for (int y = 0; y < qrShort.size && deterministic; y++) {
            for (int x = 0; x < qrShort.size; x++) {
                if (qrAgain.modules[y][x] != qrShort.modules[y][x]) {
                    deterministic = false;
                    break;
                }
            }
        }
        check(deterministic, "qr: hasil deterministik untuk teks sama");
        boolean qrRejected = false;
        try {
            char[] huge = new char[2332];
            java.util.Arrays.fill(huge, 'a');
            QrCode.encode(new String(huge));
        } catch (IllegalArgumentException e) {
            qrRejected = true;
        }
        check(qrRejected, "qr: teks >2331 byte ditolak jelas");
        boolean qrEmptyRejected = false;
        try {
            QrCode.encode("");
        } catch (IllegalArgumentException e) {
            qrEmptyRejected = true;
        }
        check(qrEmptyRejected, "qr: teks kosong ditolak");

        // ---- LogDisplay: pemotongan tampilan log (lag v1.3.3) ----
        StringBuilder bigLog = new StringBuilder();
        for (int i = 1; i <= 400; i++) bigLog.append("baris-").append(i).append('\n');
        String fullLog = bigLog.toString();
        LogDisplay.Result capped = LogDisplay.cap(fullLog);
        check(capped.truncated && capped.totalLines == 400
                        && capped.shownLines == LogDisplay.MAX_DISPLAY_LINES,
                "logdisplay: 400 baris dipotong ke batas tampil");
        check(capped.text.startsWith("baris-" + (400 - LogDisplay.MAX_DISPLAY_LINES + 1))
                        && capped.text.contains("baris-400"),
                "logdisplay: yang tampil baris TERAKHIR, bukan awal");
        check(capped.note().contains("150 baris terakhir dari 400"),
                "logdisplay: keterangan potong jujur");
        check(fullLog.contains("baris-1\n") && fullLog.length() > capped.text.length(),
                "logdisplay: teks penuh (salin/ekspor) tidak ikut terpotong");
        LogDisplay.Result small = LogDisplay.cap("satu\ndua\ntiga\n");
        check(!small.truncated && small.totalLines == 3
                        && small.text.equals("satu\ndua\ntiga\n")
                        && small.note().isEmpty(),
                "logdisplay: log pendek tampil utuh tanpa keterangan");
        LogDisplay.Result exact = LogDisplay.cap("a\nb\nc\n", 3);
        check(!exact.truncated && exact.shownLines == 3,
                "logdisplay: pas di batas tidak dipotong");
        LogDisplay.Result overByOne = LogDisplay.cap("a\nb\nc\nd\n", 3);
        check(overByOne.truncated && overByOne.text.equals("b\nc\nd\n")
                        && overByOne.totalLines == 4,
                "logdisplay: lebih satu baris, baris tertua dibuang");
        // Filter dulu atas seluruh log, baru tampilannya dipotong:
        // hasil filter panjang tetap dibatasi, teks penuhnya utuh.
        StringBuilder filtered = new StringBuilder();
        for (int i = 1; i <= 400; i++) {
            if (i % 2 == 0) filtered.append("cocok-").append(i).append('\n');
        }
        LogDisplay.Result filteredCap = LogDisplay.cap(filtered.toString());
        check(filteredCap.totalLines == 200 && filteredCap.truncated
                        && filteredCap.text.contains("cocok-400")
                        && !filteredCap.text.contains("cocok-2\n"),
                "logdisplay: hasil filter panjang juga dibatasi tampilannya");
        check(LogDisplay.cap("").totalLines == 0
                        && LogDisplay.cap(null).text.isEmpty(),
                "logdisplay: kosong/null aman");

        System.out.println("\nSEMUA " + checks + " CEK LOLOS");
        System.out.println("Contoh outbound vmess: " + vm.outboundJson);
    }
}
