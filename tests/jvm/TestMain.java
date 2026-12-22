import com.lorong.vpn.LinkParser;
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
                .put("link", vmessLink()).put("outbound", oldOutbound.toString()));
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
        check("rusak".equals(list.get(1).name) && "{}".equals(list.get(1).outboundJson),
                "migrasi: server link rusak dibiarkan apa adanya");
        // hasil migrasi tersimpan balik ke prefs
        JSONArray saved = new JSONArray(prefs.map.get("servers"));
        check(saved.getJSONObject(0).getString("outbound").contains("\"vnext\""),
                "migrasi: outbound baru tersimpan ke SharedPreferences");

        System.out.println("\nSEMUA " + checks + " CEK LOLOS");
        System.out.println("Contoh outbound vmess: " + vm.outboundJson);
    }
}
