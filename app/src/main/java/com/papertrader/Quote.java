package com.papertrader;

public final class Quote {
    public final double last, prevClose, high, low, bid, ask;
    public Quote(double last, double prevClose, double high, double low, double bid, double ask) {
        this.last = last; this.prevClose = prevClose; this.high = high;
        this.low = low; this.bid = bid; this.ask = ask;
    }
    public boolean tradable() { return bid > 0 && ask >= bid && prevClose > 0; }
    public double changePct() { return prevClose > 0 ? (last - prevClose) / prevClose * 100 : 0; }
    public double rangePct() { return prevClose > 0 ? (high - low) / prevClose * 100 : 0; }
    public double spreadPct() { return tradable() ? (ask - bid) / ask * 100 : 1e9; }
}
