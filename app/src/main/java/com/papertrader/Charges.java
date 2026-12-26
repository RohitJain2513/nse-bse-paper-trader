package com.papertrader;

/** Indian equity intraday charges. Rates can change: check your broker's charge list. */
public final class Charges {
    public double brokeragePct = 0.1;   // per order, whichever of pct or cap is lower
    public double brokerageCap = 20;
    public double brokerageMin = 0;     // Angel One charges at least Rs 5
    public double sttSellPct = 0.025;
    public double txnNsePct = 0.00307;
    public double txnBsePct = 0.00375;  // BSE can differ by scrip group
    public double sebiPct = 0.0001;     // Rs 10 per crore
    public double stampBuyPct = 0.003;
    public double gstPct = 18;          // on brokerage + exchange + SEBI

    /** Total charges for one executed order. */
    public double order(boolean buy, double value, boolean bse) {
        double brokerage = Math.min(brokerageCap, Math.max(brokerageMin, value * brokeragePct / 100));
        double exchange = value * (bse ? txnBsePct : txnNsePct) / 100;
        double sebi = value * sebiPct / 100;
        double gst = (brokerage + exchange + sebi) * gstPct / 100;
        double side = value * (buy ? stampBuyPct : sttSellPct) / 100;
        return brokerage + exchange + sebi + gst + side;
    }
}
