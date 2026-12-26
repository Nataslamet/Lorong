package com.lorong.vpn;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Rakit config Xray lengkap dari outbound server terpilih.
 * Inbound TUN ditangani Xray core sendiri (fd dari VpnService),
 * inbound SOCKS lokal untuk cek IP keluar.
 */
public final class XrayConfig {
    public static final int SOCKS_PORT = 10808;

    /** Opsi routing/DNS/mux. Default = perilaku v1.0.2 (global). */
    public static final class Options {
        public String routingMode = "global"; // global / direct / rule
        public java.util.List<String> dnsServers = null; // null = default
        public boolean mux = false;
    }

    private XrayConfig() {}

    public static String build(String outboundJson) throws Exception {
        return build(outboundJson, new Options());
    }

    public static String build(String outboundJson, Options o) throws Exception {
        if (o == null) o = new Options();
        JSONObject root = new JSONObject();
        root.put("log", new JSONObject().put("loglevel", "warning"));

        JSONObject policy = new JSONObject();
        policy.put("levels", new JSONObject().put("8", new JSONObject()
                .put("handshake", 4)
                .put("connIdle", 300)
                .put("uplinkOnly", 1)
                .put("downlinkOnly", 1)));
        policy.put("system", new JSONObject()
                .put("statsOutboundUplink", true)
                .put("statsOutboundDownlink", true));
        root.put("policy", policy);
        root.put("stats", new JSONObject());

        JSONArray inbounds = new JSONArray();
        JSONObject socks = new JSONObject();
        socks.put("tag", "socks");
        socks.put("port", SOCKS_PORT);
        socks.put("listen", "127.0.0.1");
        socks.put("protocol", "socks");
        socks.put("settings", new JSONObject()
                .put("auth", "noauth")
                .put("udp", true)
                .put("userLevel", 8));
        // Tanpa sniffing di inbound SOCKS lokal: pemakainya hanya
        // cek IP + Tes Ping lewat tunnel dari aplikasi sendiri.
        // Sniffing TLS akan menunggu payload pertama (ClientHello)
        // sebelum dial, padahal Tes Ping sengaja tidak mengirim
        // data apa pun sesudah CONNECT — angkanya jadi kegedean
        // sebesar timeout sniff. Trafik aplikasi lewat TUN tetap
        // di-sniff seperti sebelumnya.
        inbounds.put(socks);

        JSONObject tun = new JSONObject();
        tun.put("tag", "tun");
        tun.put("protocol", "tun");
        tun.put("settings", new JSONObject()
                .put("name", "xray0")
                .put("MTU", 1500)
                .put("userLevel", 8));
        tun.put("sniffing", sniffing());
        inbounds.put(tun);
        root.put("inbounds", inbounds);

        JSONArray outbounds = new JSONArray();
        JSONObject proxy = new JSONObject(outboundJson);
        JSONObject mux = new JSONObject().put("enabled", o.mux);
        if (o.mux) mux.put("concurrency", 8);
        proxy.put("mux", mux);
        outbounds.put(proxy);
        outbounds.put(new JSONObject()
                .put("tag", "direct")
                .put("protocol", "freedom")
                .put("settings", new JSONObject().put("domainStrategy", "UseIP")));
        outbounds.put(new JSONObject()
                .put("tag", "block")
                .put("protocol", "blackhole")
                .put("settings", new JSONObject()
                        .put("response", new JSONObject().put("type", "http"))));
        root.put("outbounds", outbounds);

        root.put("routing", routing(o.routingMode));

        JSONObject dns = new JSONObject();
        dns.put("hosts", new JSONObject());
        JSONArray dnsServers = new JSONArray();
        if (o.dnsServers != null) {
            for (String s : o.dnsServers) {
                if (s != null && !s.trim().isEmpty()) dnsServers.put(s.trim());
            }
        }
        if (dnsServers.length() == 0) {
            dnsServers.put("1.1.1.1");
            dnsServers.put("8.8.8.8");
        }
        dns.put("servers", dnsServers);
        dns.put("queryStrategy", "UseIPv4");
        root.put("dns", dns);

        return root.toString();
    }

    private static JSONObject routing(String mode) throws Exception {
        String m = mode == null ? "global" : mode.trim().toLowerCase();
        JSONArray rules = new JSONArray();
        String domainStrategy = "AsIs";
        switch (m) {
            case "direct":
                // Inbound SOCKS lokal (cek IP + Tes Ping lewat tunnel)
                // tetap lewat proxy, supaya label "lewat tunnel"
                // jujur walau trafik aplikasi lain direct. Rule ini
                // harus sebelum rule direct umum di bawahnya.
                JSONArray socksInbound = new JSONArray();
                socksInbound.put("socks");
                rules.put(new JSONObject()
                        .put("type", "field")
                        .put("inboundTag", socksInbound)
                        .put("outboundTag", "proxy"));
                rules.put(new JSONObject()
                        .put("type", "field")
                        .put("network", "tcp,udp")
                        .put("outboundTag", "direct"));
                break;
            case "rule":
                domainStrategy = "IPIfNonMatch";
                rules.put(new JSONObject()
                        .put("type", "field")
                        .put("domain", new JSONArray().put("geosite:category-ads-all"))
                        .put("outboundTag", "block"));
                rules.put(new JSONObject()
                        .put("type", "field")
                        .put("ip", new JSONArray().put("geoip:private").put("geoip:id"))
                        .put("outboundTag", "direct"));
                // Catatan: kategori "geosite:id" TIDAK ada di geosite.dat
                // bawaan libv2ray (terverifikasi parse protobuf 2026-12-22:
                // 1568 kategori, ada CATEGORY-ADS-ALL, tidak ada ID) —
                // memakainya bikin core gagal start. Domain Indonesia
                // tertangkap rule geoip:id di atas via IPIfNonMatch.
                break;
            case "global":
            default:
                // global (dan mode tidak dikenal): semua lewat proxy,
                // persis v1.0.2.
                break;
        }
        return new JSONObject()
                .put("domainStrategy", domainStrategy)
                .put("rules", rules);
    }

    private static JSONObject sniffing() throws Exception {
        JSONArray dest = new JSONArray();
        dest.put("http");
        dest.put("tls");
        dest.put("quic");
        return new JSONObject()
                .put("enabled", true)
                .put("destOverride", dest)
                .put("routeOnly", false);
    }
}
