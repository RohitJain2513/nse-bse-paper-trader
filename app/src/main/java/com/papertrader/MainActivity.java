package com.papertrader;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int INK = 0xFF17202A, GREY = 0xFF6B7280, BG = 0xFFF3F4F6,
            BLUE = 0xFF1D4ED8, GREEN = 0xFF15803D, RED = 0xFFB91C1C, AMBER = 0xFFB45309;
    private static final String SYMBOLS = "ADANIENT,ADANIPORTS,APOLLOHOSP,ASIANPAINT,AXISBANK,"
            + "BAJAJ-AUTO,BAJFINANCE,BAJAJFINSV,BEL,BHARTIARTL,CIPLA,COALINDIA,DRREDDY,EICHERMOT,ETERNAL,"
            + "GRASIM,HCLTECH,HDFCBANK,HDFCLIFE,HINDALCO,HINDUNILVR,ICICIBANK,INDIGO,INFY,ITC,JIOFIN,"
            + "JSWSTEEL,KOTAKBANK,LT,M&M,MARUTI,MAXHEALTH,NESTLEIND,NTPC,ONGC,POWERGRID,RELIANCE,"
            + "SBILIFE,SBIN,SHRIRAMFIN,SUNPHARMA,TATACONSUM,TATASTEEL,TCS,TECHM,TITAN,TRENT,ULTRACEMCO,"
            + "WIPRO,TMPV";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private SharedPreferences prefs;
    private LinearLayout body;
    private TextView badge, pnl, summary, status;
    private Button startButton;
    private final Button[] tabs = new Button[3];
    private EditText token, watchlist, apiKey, clientCode, pin, totp;
    private boolean angel;
    private final EditText[] numbers = new EditText[9];

    // Session state, used only on the UI thread.
    private int tab, session;
    private boolean running, demoMode;
    private Engine engine = new Engine(new Engine.Settings());
    private List<Stock> stocks = new ArrayList<>();

    private static final String[] LABELS = {"Money per trade (₹)", "Max open trades",
            "Stocks to watch (10 to 20)", "Gainer/loser if moved at least %", "Wait for a dip or bounce of %",
            "Profit target after charges %", "Stop loss %", "Stop for the day after losing (₹)",
            "Your income tax rate %"};
    private static final String[] DEFAULTS = {"25000", "3", "15", "1.0", "0.3", "0.3", "0.5", "750", "31.2"};

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        getWindow().setStatusBarColor(Color.WHITE);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);

        LinearLayout root = column();
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        LinearLayout head = column();
        head.setBackgroundColor(Color.WHITE);
        head.setPadding(dp(16), dp(12), dp(16), dp(8));
        badge = label(head, "PAPER TRADING · no real orders", 12, AMBER, true);
        label(head, "Profit / loss after charges", 13, GREY, false);
        pnl = label(head, "₹0.00", 34, INK, true);
        summary = label(head, "No trades yet", 13, GREY, false);
        status = label(head, "Press Start demo to try it, or add your token in Settings.", 13, INK, false);
        LinearLayout buttons = row(head);
        startButton = button(buttons, "Start live", v -> { if (running) stop("Stopped."); else startLive(); });
        button(buttons, "Start demo", v -> startDemo());
        LinearLayout bar = row(head);
        String[] names = {"Movers", "Trades", "Settings"};
        for (int i = 0; i < 3; i++) {
            final int n = i;
            tabs[i] = button(bar, names[i], v -> show(n));
        }
        root.addView(head);

        body = column();
        body.setPadding(dp(12), dp(8), dp(12), dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        buildInputs();
        show(0);
        if (getIntent().getBooleanExtra("demo", false)) {
            startDemo();
            show(getIntent().getIntExtra("tab", 0));
        }
    }

    private void buildInputs() {
        angel = prefs.getBoolean("angel", true);
        token = secret(prefs.getString("token", ""));
        apiKey = secret(prefs.getString("apiKey", ""));
        clientCode = new EditText(this);
        clientCode.setSingleLine(true);
        clientCode.setText(prefs.getString("client", ""));
        pin = secret("");
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        totp = new EditText(this);
        totp.setInputType(InputType.TYPE_CLASS_NUMBER);
        watchlist = new EditText(this);
        watchlist.setTextSize(13);
        watchlist.setText(prefs.getString("symbols", SYMBOLS));
        for (int i = 0; i < numbers.length; i++) {
            numbers[i] = new EditText(this);
            numbers[i].setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            numbers[i].setText(prefs.getString("n" + i, DEFAULTS[i]));
        }
    }

    private EditText secret(String value) {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setText(value);
        return field;
    }

    private static String text(EditText field) { return field.getText().toString().trim(); }

    /** Reads and saves the settings; returns null if a value is not usable. */
    private Engine.Settings readSettings() {
        double[] v = new double[numbers.length];
        SharedPreferences.Editor edit = prefs.edit();
        for (int i = 0; i < v.length; i++) {
            String text = numbers[i].getText().toString().trim();
            try {
                v[i] = Double.parseDouble(text);
            } catch (NumberFormatException e) {
                return null;
            }
            edit.putString("n" + i, text);
        }
        edit.putString("token", token.getText().toString().trim());
        // The PIN and one-time code are never saved.
        edit.putBoolean("angel", angel);
        edit.putString("apiKey", text(apiKey));
        edit.putString("client", text(clientCode).toUpperCase(Locale.ROOT));
        edit.putString("symbols", watchlist.getText().toString());
        edit.apply();
        if (v[0] <= 0 || v[1] < 1 || v[6] <= 0 || v[7] <= 0) return null;
        Engine.Settings s = new Engine.Settings();
        s.capital = v[0];
        s.maxOpen = (int) v[1];
        s.topCount = (int) Math.max(10, Math.min(20, v[2]));
        s.minMovePct = v[3];
        s.pullbackPct = v[4];
        s.targetPct = v[5];
        s.stopPct = v[6];
        s.dailyLossLimit = v[7];
        s.taxPct = v[8];
        return s;
    }

    private boolean begin(boolean demo) {
        Engine.Settings s = readSettings();
        if (s == null) {
            status.setText("Check Settings: every box needs a sensible number.");
            show(2);
            return false;
        }
        if (running) stop("");
        engine = new Engine(s);
        stocks = new ArrayList<>();
        demoMode = demo;
        running = true;
        session++;
        startButton.setText("STOP");
        badge.setText(demo ? "DEMO · made-up prices, not the market" : "LIVE PRICES · paper trading only");
        show(0);
        return true;
    }

    private void startDemo() {
        if (!begin(true)) return;
        status.setText("Demo running.");
        Demo demo = new Demo(System.currentTimeMillis());
        stocks = demo.stocks;
        demoTick(session, demo);
    }

    private void demoTick(int id, Demo demo) {
        if (!running || id != session) return;
        engine.step(stocks, 600, now("HH:mm:ss"));
        refreshScreen();
        demo.tick();
        ui.postDelayed(() -> demoTick(id, demo), 700);
    }

    private void startLive() {
        String problem = null;
        String client = text(clientCode).toUpperCase(Locale.ROOT);
        if (!angel) {
            if (text(token).isEmpty()) problem = "Paste your Upstox Analytics Token in Settings first.";
        } else if (text(apiKey).isEmpty() || client.isEmpty()) {
            problem = "Enter your Angel One API key and client code in Settings.";
        } else if (!AngelOne.signedIn(client) && (text(pin).isEmpty() || text(totp).length() != 6)) {
            problem = "Enter your PIN and the current 6-digit TOTP in Settings.";
        }
        if (problem != null) {
            status.setText(problem);
            show(2);
            return;
        }
        if (!begin(false)) return;
        status.setText("Loading the stock list (first time may take a minute)...");
        List<String> symbols = new ArrayList<>();
        for (String s : watchlist.getText().toString().toUpperCase(Locale.ROOT).split("[,\\s]+")) {
            if (!s.isEmpty()) symbols.add(s);
        }
        if (symbols.size() > 250) symbols = symbols.subList(0, 250);
        Feed api = angel
                ? new AngelOne(text(apiKey), text(clientCode).toUpperCase(Locale.ROOT), text(pin), text(totp))
                : new Upstox(text(token));
        if (angel) engine.charges.brokerageMin = 5;
        totp.setText("");
        List<String> list = symbols;
        int id = session;
        worker.execute(() -> {
            try {
                api.load(list);
                ui.post(() -> { if (running && id == session) livePoll(id, api, list.size()); });
            } catch (Exception e) {
                ui.post(() -> { if (running && id == session) stop("Could not start: " + e.getMessage()); });
            }
        });
    }

    private void livePoll(int id, Feed api, int asked) {
        if (!running || id != session) return;
        worker.execute(() -> {
            try {
                long began = System.currentTimeMillis();
                api.refresh();
                boolean open = api.marketOpen();
                long took = System.currentTimeMillis() - began;
                // Copy prices here so the screen never reads them while they change.
                List<Stock> fresh = new ArrayList<>();
                for (Stock s : api.stocks()) {
                    Stock copy = new Stock(s.symbol);
                    copy.nse = s.nse;
                    copy.bse = s.bse;
                    fresh.add(copy);
                }
                ui.post(() -> {
                    if (!running || id != session) return;
                    merge(fresh);
                    if (!open) {
                        status.setText("Market is closed. Showing last prices; no trades.");
                    } else if (took > 6000) {
                        status.setText("Slow network (" + took + " ms): skipped this update.");
                    } else {
                        engine.step(stocks, indiaMinute(), now("HH:mm:ss"));
                        status.setText("Updated " + now("HH:mm:ss") + " · " + stocks.size() + " of "
                                + asked + " symbols found");
                    }
                    refreshScreen();
                });
            } catch (Exception e) {
                ui.post(() -> { if (running && id == session) status.setText("Price update failed: " + e.getMessage()); });
            }
            ui.postDelayed(() -> livePoll(id, api, asked), 5000);
        });
    }

    /** Keep each stock's history and open trade, and replace only its prices. */
    private void merge(List<Stock> fresh) {
        if (stocks.isEmpty()) {
            stocks = fresh;
            return;
        }
        for (int i = 0; i < stocks.size() && i < fresh.size(); i++) {
            stocks.get(i).nse = fresh.get(i).nse;
            stocks.get(i).bse = fresh.get(i).bse;
        }
    }

    private void stop(String why) {
        if (running) engine.closeAll(stocks, now("HH:mm:ss"), "Stopped by you");
        running = false;
        session++;
        startButton.setText("Start live");
        status.setText(why);
        refreshScreen();
    }

    private void refreshScreen() {
        pnl.setText(money(engine.net));
        pnl.setTextColor(engine.net > 0 ? GREEN : engine.net < 0 ? RED : INK);
        int wins = 0;
        for (Engine.Trade t : engine.trades) if (t.net > 0) wins++;
        summary.setText(engine.trades.size() + " closed · " + wins + " profitable · "
                + engine.openCount(stocks) + " open\nCharges paid " + money(engine.totalCharges)
                + " · after income tax " + money(engine.afterTax()));
        if (tab != 2) fill();
    }

    private void show(int n) {
        tab = n;
        for (int i = 0; i < 3; i++) style(tabs[i], i == n ? BLUE : 0xFFE5E7EB, i == n ? Color.WHITE : INK);
        fill();
    }

    private void fill() {
        body.removeAllViews();
        if (tab == 0) movers();
        else if (tab == 1) history();
        else settingsPage();
    }

    private void movers() {
        List<Stock> list = engine.movers(stocks);
        for (Stock s : stocks) if (s.position != null && !list.contains(s)) list.add(0, s);
        if (list.isEmpty()) {
            label(body, running ? "No stock has moved enough yet." : "Nothing to show until you press Start.", 15, GREY, false);
        }
        for (Stock s : list) {
            Quote q = s.main();
            if (q == null) continue;
            LinearLayout card = card();
            double change = q.changePct();
            label(card, s.symbol + "   " + (change >= 0 ? "▲ " : "▼ ")
                    + String.format(Locale.US, "%.2f%%", Math.abs(change)), 17, change >= 0 ? GREEN : RED, true);
            label(card, "NSE " + price(s.nse) + "   BSE " + price(s.bse)
                    + String.format(Locale.US, "   day range %.1f%%", q.rangePct()), 13, GREY, false);
            Stock.Position p = s.position;
            if (p == null) {
                label(card, s.note, 14, INK, false);
            } else {
                label(card, String.format(Locale.US, "%s %d on %s at ₹%.2f\nTarget ₹%.2f · stop ₹%.2f",
                        p.isLong ? "BOUGHT" : "SOLD SHORT", p.qty, p.bse ? "BSE" : "NSE", p.entry,
                        p.target, p.stop), 14, BLUE, true);
            }
        }
    }

    private void history() {
        if (engine.trades.isEmpty()) {
            label(body, "No closed trades yet.", 15, GREY, false);
            return;
        }
        button(body, "Share as CSV", v -> {
            StringBuilder csv = new StringBuilder(demoMode ? "DEMO DATA\n" : "");
            csv.append("time,symbol,exchange,side,qty,entry,exit,charges,net,reason\n");
            for (Engine.Trade t : engine.trades) {
                csv.append(String.format(Locale.US, "%s,%s,%s,%s,%d,%.2f,%.2f,%.2f,%.2f,%s%n", t.time,
                        t.symbol, t.exchange, t.side, t.qty, t.entry, t.exit, t.charges, t.net, t.reason));
            }
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, csv.toString());
            startActivity(Intent.createChooser(send, "Share trades"));
        });
        for (Engine.Trade t : engine.trades) {
            LinearLayout card = card();
            label(card, t.symbol + "   " + money(t.net), 17, t.net > 0 ? GREEN : RED, true);
            label(card, String.format(Locale.US, "%s · %s · %d shares\n₹%.2f → ₹%.2f · charges ₹%.2f\n%s at %s",
                    t.side, t.exchange, t.qty, t.entry, t.exit, t.charges, t.reason, t.time), 13, GREY, false);
        }
    }

    private void settingsPage() {
        label(body, "Broker for live prices", 13, GREY, false);
        LinearLayout choice = row(body);
        Button first = button(choice, "Angel One", v -> { angel = true; fill(); });
        Button second = button(choice, "Upstox", v -> { angel = false; fill(); });
        style(angel ? second : first, 0xFFE5E7EB, INK);
        if (angel) {
            label(body, "SmartAPI key (saved on this phone)", 13, GREY, false);
            add(apiKey);
            label(body, "Client code", 13, GREY, false);
            add(clientCode);
            label(body, "PIN (not saved)", 13, GREY, false);
            add(pin);
            label(body, "Current 6-digit TOTP (not saved)", 13, GREY, false);
            add(totp);
            label(body, "Fill these in, then press Start live. This app only reads prices.", 12, GREY, false);
        } else {
            label(body, "Upstox Analytics Token (read-only, stays on this phone)", 13, GREY, false);
            add(token);
        }
        for (int i = 0; i < numbers.length; i++) {
            label(body, LABELS[i], 13, GREY, false);
            add(numbers[i]);
        }
        label(body, "Stocks to scan (NSE symbols, comma separated)", 13, GREY, false);
        add(watchlist);
        label(body, "Changes apply at the next Start. Brokerage assumed: 0.1% per order, at most ₹20.", 12, GREY, false);
    }

    private void add(EditText field) {
        if (field.getParent() != null) ((LinearLayout) field.getParent()).removeView(field);
        body.addView(field);
    }

    private static String price(Quote q) {
        return q == null ? "–" : String.format(Locale.US, "%.2f", q.last);
    }

    private static String money(double v) {
        return (v < 0 ? "-₹" : "₹") + String.format(Locale.US, "%,.2f", Math.abs(v));
    }

    private static String now(String pattern) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return f.format(new Date());
    }

    private static int indiaMinute() {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"));
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout l = new LinearLayout(this);
        parent.addView(l, new LinearLayout.LayoutParams(-1, -2));
        return l;
    }

    private LinearLayout card() {
        LinearLayout c = column();
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.WHITE);
        shape.setCornerRadius(dp(12));
        c.setBackground(shape);
        c.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, 0, 0, dp(8));
        body.addView(c, p);
        return c;
    }

    private TextView label(LinearLayout parent, String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(2), 0, dp(2));
        parent.addView(t);
        return t;
    }

    private Button button(LinearLayout parent, String s, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(click);
        style(b, BLUE, Color.WHITE);
        boolean horizontal = parent.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(horizontal ? 0 : -1, dp(44), horizontal ? 1 : 0);
        p.setMargins(dp(3), dp(4), dp(3), dp(4));
        parent.addView(b, p);
        return b;
    }

    private void style(Button b, int fill, int text) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(10));
        b.setBackground(shape);
        b.setTextColor(text);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (running) stop("Stopped because the app left the screen. Open trades were closed.");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        worker.shutdownNow();
    }
}
