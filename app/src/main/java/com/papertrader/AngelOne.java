package com.papertrader;

import android.util.JsonReader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Angel One SmartAPI. This class calls only login and market quote: it has no order calls.
 * The session token itself could trade, so it is kept in memory and never written to storage.
 */
final class AngelOne implements Feed {
    private static final String ROOT = "https://apiconnect.angelone.in";
    private static final String MASTER =
            "https://margincalculator.angelbroking.com/OpenAPI_File/files/OpenAPIScripMaster.json";
    private static final TimeZone INDIA = TimeZone.getTimeZone("Asia/Kolkata");

    // Reused until the app is closed or the day changes.
    private static String session, sessionOwner, sessionDay;

    private final String apiKey, client, pin, totp;
    private final Map<String, Stock> byId = new HashMap<>();   // "NSE:3045"
    private final List<List<String>> groups = new ArrayList<>(); // ids of one stock stay together
    private final List<Stock> stocks = new ArrayList<>();
    private long newestPrice;

    AngelOne(String apiKey, String client, String pin, String totp) {
        this.apiKey = apiKey;
        this.client = client;
        this.pin = pin;
        this.totp = totp;
    }

    static synchronized boolean signedIn(String client) {
        return session != null && client.equals(sessionOwner) && today().equals(sessionDay);
    }

    private static String today() {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.US);
        f.setTimeZone(INDIA);
        return f.format(new Date());
    }

    private JSONObject post(String path, JSONObject body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(ROOT + path).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("X-UserType", "USER");
        c.setRequestProperty("X-SourceID", "WEB");
        c.setRequestProperty("X-ClientLocalIP", "127.0.0.1");
        c.setRequestProperty("X-ClientPublicIP", "127.0.0.1");
        c.setRequestProperty("X-MACAddress", "00:00:00:00:00:00");
        c.setRequestProperty("X-PrivateKey", apiKey);
        if (session != null) c.setRequestProperty("Authorization", "Bearer " + session);
        try {
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
                in.close();
            }
            String text = bytes.toString("UTF-8");
            if (!text.trim().startsWith("{")) throw new Exception("Angel One returned HTTP " + code + " " + text.trim());
            JSONObject reply = new JSONObject(text);
            if (code != 200 || !reply.optBoolean("status", reply.optBoolean("success", false))) {
                String error = reply.optString("errorcode", reply.optString("errorCode"));
                // AG8001 to AG8003: the session token is no longer accepted.
                if (code == 401 || error.startsWith("AG800")) session = null;
                throw new Exception("Angel One: " + reply.optString("message", "HTTP " + code) + " " + error);
            }
            return reply;
        } finally {
            c.disconnect();
        }
    }

    private void signIn() throws Exception {
        if (signedIn(client)) return;
        session = null;
        JSONObject body = new JSONObject().put("clientcode", client).put("password", pin).put("totp", totp);
        JSONObject data = post("/rest/auth/angelbroking/user/v1/loginByPassword", body).getJSONObject("data");
        synchronized (AngelOne.class) {
            session = data.getString("jwtToken");
            sessionOwner = client;
            sessionDay = today();
        }
    }

    @Override
    public void load(List<String> symbols) throws Exception {
        signIn();
        Map<String, Stock> wanted = new LinkedHashMap<>();
        for (String s : symbols) wanted.put(s, new Stock(s));
        Map<Stock, List<String>> ids = new LinkedHashMap<>();
        HttpURLConnection c = (HttpURLConnection) new URL(MASTER).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(30000);
        try (JsonReader r = new JsonReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            r.beginArray();
            while (r.hasNext()) {
                String exchange = "", symbol = "", token = "";
                r.beginObject();
                while (r.hasNext()) {
                    String name = r.nextName();
                    if (name.equals("exch_seg")) exchange = r.nextString();
                    else if (name.equals("symbol")) symbol = r.nextString();
                    else if (name.equals("token")) token = r.nextString();
                    else r.skipValue();
                }
                r.endObject();
                // NSE shares are listed as NAME-EQ, BSE shares as NAME.
                Stock stock = null;
                if (exchange.equals("NSE") && symbol.endsWith("-EQ")) {
                    stock = wanted.get(symbol.substring(0, symbol.length() - 3));
                } else if (exchange.equals("BSE")) {
                    stock = wanted.get(symbol);
                }
                if (stock == null) continue;
                byId.put(exchange + ":" + token, stock);
                List<String> list = ids.get(stock);
                if (list == null) ids.put(stock, list = new ArrayList<>());
                list.add(exchange + ":" + token);
            }
            r.endArray();
        } finally {
            c.disconnect();
        }
        for (Stock s : wanted.values()) {
            if (!ids.containsKey(s)) continue;
            stocks.add(s);
            groups.add(ids.get(s));
        }
        if (stocks.isEmpty()) throw new Exception("None of the watchlist symbols were found");
    }

    @Override
    public List<Stock> stocks() { return stocks; }

    /** Weekday market hours, and prices that are still arriving (this covers holidays). */
    @Override
    public boolean marketOpen() {
        Calendar now = Calendar.getInstance(INDIA);
        int day = now.get(Calendar.DAY_OF_WEEK);
        int minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        return day != Calendar.SATURDAY && day != Calendar.SUNDAY
                && minute >= Engine.OPEN && minute < Engine.CLOSE
                && System.currentTimeMillis() - newestPrice < 180000;
    }

    /** At most 50 instruments per call and one call per second. */
    @Override
    public void refresh() throws Exception {
        for (Stock s : stocks) { s.nse = null; s.bse = null; }
        List<String> batch = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++) {
            batch.addAll(groups.get(i));
            if (i + 1 == groups.size() || batch.size() + groups.get(i + 1).size() > 50) {
                fetch(batch);
                batch.clear();
                Thread.sleep(1100);
            }
        }
    }

    private void fetch(List<String> ids) throws Exception {
        JSONObject tokens = new JSONObject();
        for (String id : ids) {
            String[] part = id.split(":", 2);
            if (!tokens.has(part[0])) tokens.put(part[0], new JSONArray());
            tokens.getJSONArray(part[0]).put(part[1]);
        }
        JSONObject body = new JSONObject().put("mode", "FULL").put("exchangeTokens", tokens);
        JSONArray rows = post("/rest/secure/angelbroking/market/v1/quote", body)
                .getJSONObject("data").getJSONArray("fetched");
        SimpleDateFormat time = new SimpleDateFormat("dd-MMM-yyyy HH:mm:ss", Locale.US);
        time.setTimeZone(INDIA);
        for (int i = 0; i < rows.length(); i++) {
            JSONObject q = rows.getJSONObject(i);
            String exchange = q.optString("exchange");
            Stock s = byId.get(exchange + ":" + q.optString("symbolToken"));
            JSONObject depth = q.optJSONObject("depth");
            double last = q.optDouble("ltp", 0);
            if (s == null || depth == null || last <= 0) continue;
            Date stamp = time.parse(q.optString("exchFeedTime"), new java.text.ParsePosition(0));
            if (stamp == null) continue;
            newestPrice = Math.max(newestPrice, stamp.getTime());
            // A price more than five minutes old is not traded on.
            boolean stale = System.currentTimeMillis() - stamp.getTime() > 300000;
            Quote quote = new Quote(last, q.optDouble("close", 0), q.optDouble("high", last),
                    q.optDouble("low", last), stale ? 0 : best(depth.optJSONArray("buy")),
                    stale ? 0 : best(depth.optJSONArray("sell")));
            if (exchange.equals("BSE")) s.bse = quote; else s.nse = quote;
        }
    }

    private static double best(JSONArray side) {
        JSONObject first = side == null ? null : side.optJSONObject(0);
        return first == null || first.optInt("quantity", 0) <= 0 ? 0 : first.optDouble("price", 0);
    }
}
