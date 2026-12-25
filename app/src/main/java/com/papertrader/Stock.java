package com.papertrader;

import java.util.ArrayDeque;

public final class Stock {
    public final String symbol;
    public Quote nse, bse;                 // either may be null
    final ArrayDeque<Double> recent = new ArrayDeque<>();
    public Position position;
    int cooldown;
    public String note = "";

    public Stock(String symbol) { this.symbol = symbol; }

    /** NSE is the reference price; BSE is used only if NSE is missing. */
    public Quote main() { return nse != null ? nse : bse; }

    public static final class Position {
        public boolean isLong, bse;
        public int qty;
        public double entry, target, stop, entryCharges;
    }
}
