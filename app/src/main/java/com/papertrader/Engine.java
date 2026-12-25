package com.papertrader;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Paper trading rules. No Android or network code, and nothing that can place an order. */
public final class Engine {
    public static final int OPEN = 9 * 60 + 15, FIRST_ENTRY = 9 * 60 + 20,
            LAST_ENTRY = 14 * 60 + 45, SQUARE_OFF = 15 * 60 + 10, CLOSE = 15 * 60 + 30;
    private static final int WINDOW = 20, COOLDOWN = 20;

    public static final class Settings {
        public int topCount = 15, maxOpen = 3;
        public double capital = 25000;
        public double minMovePct = 1.0;    // day change needed to count as gainer or loser
        public double pullbackPct = 0.3;   // dip (or bounce) to wait for before entering
        public double targetPct = 0.3;     // profit wanted AFTER charges
        public double stopPct = 0.5;       // price move against you that closes the trade
        public double maxSpreadPct = 0.1;
        public double dailyLossLimit = 750;
        public double taxPct = 31.2;       // your income tax rate, applied to a net profit only
    }

    public static final class Trade {
        public String time, symbol, exchange, side, reason;
        public int qty;
        public double entry, exit, charges, net;
    }

    public final Settings settings;
    public final Charges charges = new Charges();
    public final List<Trade> trades = new ArrayList<>();
    public double net, totalCharges;
    public boolean halted;

    public Engine(Settings s) { settings = s; }

    public double afterTax() { return net > 0 ? net * (1 - settings.taxPct / 100) : net; }

    public int openCount(List<Stock> stocks) {
        int n = 0;
        for (Stock s : stocks) if (s.position != null) n++;
        return n;
    }

    /** The most volatile stocks that are clearly up or down today. */
    public List<Stock> movers(List<Stock> all) {
        List<Stock> out = new ArrayList<>();
        for (Stock s : all) {
            Quote q = s.main();
            if (q != null && Math.abs(q.changePct()) >= settings.minMovePct) out.add(s);
        }
        out.sort((a, b) -> Double.compare(b.main().rangePct(), a.main().rangePct()));
        return out.size() > settings.topCount ? new ArrayList<>(out.subList(0, settings.topCount)) : out;
    }

    /** Price at which closing the trade leaves the wanted profit after all charges. */
    double targetPrice(boolean isLong, boolean bse, int qty, double entry, double entryCharges) {
        double wanted = entry * qty * settings.targetPct / 100;
        double price = entry;
        for (int i = 0; i < 6; i++) {
            double exitCharges = charges.order(!isLong, price * qty, bse);
            double needed = (wanted + entryCharges + exitCharges) / qty;
            price = isLong ? entry + needed : entry - needed;
        }
        return price;
    }

    /** Call once per price update. minute = minutes since midnight in India. */
    public void step(List<Stock> all, int minute, String time) {
        for (Stock s : all) {
            if (s.cooldown > 0) s.cooldown--;
            if (s.position != null) manage(s, minute, time);
        }
        if (net <= -settings.dailyLossLimit) {
            halted = true;
            closeAll(all, time, "Daily loss limit");
        }
        List<Stock> movers = movers(all);
        for (Stock s : all) {
            Quote q = s.main();
            if (q == null) continue;
            if (s.position == null) {
                if (!movers.contains(s)) s.note = "Not a top mover";
                else if (halted) s.note = "Stopped: daily loss limit";
                else if (minute < FIRST_ENTRY || minute > LAST_ENTRY) s.note = "Outside entry hours";
                else if (s.cooldown > 0) s.note = "Resting after last trade";
                else consider(s, all);
            }
            s.recent.addLast(q.last);
            while (s.recent.size() > WINDOW) s.recent.removeFirst();
        }
    }

    private void consider(Stock s, List<Stock> all) {
        Quote q = s.main();
        boolean gainer = q.changePct() > 0;
        s.note = gainer ? "Waiting for a dip to buy" : "Waiting for a bounce to sell";
        if (s.recent.size() < 5) { s.note = "Watching prices"; return; }
        double previous = s.recent.peekLast(), high = q.last, low = q.last;
        for (double p : s.recent) { high = Math.max(high, p); low = Math.min(low, p); }
        boolean signal = gainer
                ? q.last > previous && (high - previous) / high * 100 >= settings.pullbackPct
                : q.last < previous && (previous - low) / low * 100 >= settings.pullbackPct;
        if (!signal) return;
        if (openCount(all) >= settings.maxOpen) { s.note = "Signal skipped: too many open trades"; return; }

        // Trade on whichever exchange has the smaller buy/sell gap.
        boolean bse = s.nse == null || (s.bse != null && s.bse.spreadPct() < s.nse.spreadPct());
        Quote x = bse ? s.bse : s.nse;
        if (x == null || !x.tradable() || x.spreadPct() > settings.maxSpreadPct) {
            s.note = "Signal skipped: buy/sell gap too wide";
            return;
        }
        Stock.Position p = new Stock.Position();
        p.isLong = gainer;
        p.bse = bse;
        p.entry = gainer ? x.ask : x.bid;
        p.qty = (int) (settings.capital / p.entry);
        if (p.qty < 1) { s.note = "Price is above your amount per trade"; return; }
        p.entryCharges = charges.order(p.isLong, p.entry * p.qty, bse);
        p.target = targetPrice(p.isLong, bse, p.qty, p.entry, p.entryCharges);
        p.stop = p.entry * (1 + (gainer ? -1 : 1) * settings.stopPct / 100);
        s.position = p;
    }

    private void manage(Stock s, int minute, String time) {
        Stock.Position p = s.position;
        Quote x = p.bse ? s.bse : s.nse;
        if (x == null || !x.tradable()) return;
        double now = p.isLong ? x.bid : x.ask;
        if (p.isLong ? now >= p.target : now <= p.target) close(s, now, time, "Target hit");
        else if (p.isLong ? now <= p.stop : now >= p.stop) close(s, now, time, "Stop loss");
        else if (minute >= SQUARE_OFF) close(s, now, time, "End of day");
    }

    public void closeAll(List<Stock> all, String time, String reason) {
        for (Stock s : all) {
            if (s.position == null) continue;
            Quote x = s.position.bse ? s.bse : s.nse;
            if (x != null && x.tradable()) close(s, s.position.isLong ? x.bid : x.ask, time, reason);
        }
    }

    private void close(Stock s, double price, String time, String reason) {
        Stock.Position p = s.position;
        Trade t = new Trade();
        t.time = time;
        t.symbol = s.symbol;
        t.exchange = p.bse ? "BSE" : "NSE";
        t.side = p.isLong ? "BUY then SELL" : "SELL then BUY";
        t.reason = reason;
        t.qty = p.qty;
        t.entry = p.entry;
        t.exit = price;
        t.charges = p.entryCharges + charges.order(!p.isLong, price * p.qty, p.bse);
        t.net = (p.isLong ? price - p.entry : p.entry - price) * p.qty - t.charges;
        net += t.net;
        totalCharges += t.charges;
        trades.add(0, t);
        s.position = null;
        s.cooldown = COOLDOWN;
        s.note = reason;
    }
}
