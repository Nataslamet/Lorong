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

    private XrayConfig() {}

    public static String build(String outboundJson) throws Exception {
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
        socks.put("sniffing", sniffing());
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
        outbounds.put(new JSONObject(outboundJson));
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

        root.put("routing", new JSONObject()
                .put("domainStrategy", "AsIs")
                .put("rules", new JSONArray()));

        JSONObject dns = new JSONObject();
        dns.put("hosts", new JSONObject());
        JSONArray dnsServers = new JSONArray();
        dnsServers.put("1.1.1.1");
        dnsServers.put("8.8.8.8");
        dns.put("servers", dnsServers);
        dns.put("queryStrategy", "UseIPv4");
        root.put("dns", dns);

        return root.toString();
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
