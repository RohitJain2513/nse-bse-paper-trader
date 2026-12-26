package com.papertrader;

import android.util.JsonReader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Read-only Upstox calls (GET only). */
final class Upstox implements Feed {
    private final String token;
    private final Map<String, Stock> byKey = new HashMap<>();
    private final Map<String, Boolean> isBse = new HashMap<>();
    private final List<Stock> stocks = new ArrayList<>();

    @Override
    public List<Stock> stocks() { return stocks; }

    Upstox(String token) { this.token = token; }

    private static HttpURLConnection open(String address) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        return c;
    }

    private JSONObject get(String address) throws Exception {
        HttpURLConnection c = open(address);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Authorization", "Bearer " + token);
        try {
            int code = c.getResponseCode();
            if (code == 401) throw new Exception("Upstox rejected the token. Copy it again in Settings.");
            if (code != 200) throw new Exception("Upstox returned HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
                return new JSONObject(out.toString("UTF-8"));
            }
        } finally {
            c.disconnect();
        }
    }

    /** Find the instrument keys for the watchlist in the exchange's public instrument file. */
    @Override
    public void load(List<String> symbols) throws Exception {
        Map<String, Stock> wanted = new LinkedHashMap<>();
        for (String s : symbols) wanted.put(s, new Stock(s));
        for (String exchange : new String[]{"NSE", "BSE"}) {
            HttpURLConnection c = open("https://assets.upstox.com/market-quote/instruments/exchange/" + exchange + ".json.gz");
            try (JsonReader r = new JsonReader(new InputStreamReader(
                    new GZIPInputStream(c.getInputStream()), StandardCharsets.UTF_8))) {
                r.beginArray();
                while (r.hasNext()) {
                    String segment = "", symbol = "", key = "";
                    r.beginObject();
                    while (r.hasNext()) {
                        String name = r.nextName();
                        if (name.equals("segment")) segment = r.nextString();
                        else if (name.equals("trading_symbol")) symbol = r.nextString();
                        else if (name.equals("instrument_key")) key = r.nextString();
                        else r.skipValue();
                    }
                    r.endObject();
                    if (segment.equals(exchange + "_EQ") && wanted.containsKey(symbol)) {
                        byKey.put(key, wanted.get(symbol));
                        isBse.put(key, exchange.equals("BSE"));
                    }
                }
                r.endArray();
            } finally {
                c.disconnect();
            }
        }
        for (Stock s : wanted.values()) if (byKey.containsValue(s)) stocks.add(s);
        if (stocks.isEmpty()) throw new Exception("None of the watchlist symbols were found");
    }

    @Override
    public boolean marketOpen() throws Exception {
        return "NORMAL_OPEN".equals(get("https://api.upstox.com/v2/market/status/NSE")
                .getJSONObject("data").getString("status"));
    }

    /** One call covers up to 500 instruments. */
    @Override
    public void refresh() throws Exception {
        StringBuilder keys = new StringBuilder();
        for (String k : byKey.keySet()) keys.append(keys.length() == 0 ? "" : ",").append(k);
        JSONObject data = get("https://api.upstox.com/v2/market-quote/quotes?instrument_key="
                + URLEncoder.encode(keys.toString(), "UTF-8")).getJSONObject("data");
        // A stock missing from this reply must not keep an old price.
        for (Stock s : stocks) { s.nse = null; s.bse = null; }
        Iterator<String> names = data.keys();
        while (names.hasNext()) {
            JSONObject q = data.getJSONObject(names.next());
            String key = q.optString("instrument_token");
            Stock s = byKey.get(key);
            if (s == null) continue;
            double last = q.optDouble("last_price", 0);
            JSONObject ohlc = q.optJSONObject("ohlc");
            JSONObject depth = q.optJSONObject("depth");
            if (last <= 0 || ohlc == null || depth == null) continue;
            Quote quote = new Quote(last, last - q.optDouble("net_change", 0),
                    ohlc.optDouble("high", last), ohlc.optDouble("low", last),
                    best(depth.optJSONArray("buy")), best(depth.optJSONArray("sell")));
            if (Boolean.TRUE.equals(isBse.get(key))) s.bse = quote; else s.nse = quote;
        }
    }

    private static double best(JSONArray side) {
        JSONObject first = side == null ? null : side.optJSONObject(0);
        return first == null || first.optInt("quantity", 0) <= 0 ? 0 : first.optDouble("price", 0);
    }
}
