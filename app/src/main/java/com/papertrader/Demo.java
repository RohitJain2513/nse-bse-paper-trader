package com.papertrader;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Made-up prices to try the screens when the market is closed. They prove nothing about profit. */
public final class Demo {
    private final Random random;
    public final List<Stock> stocks = new ArrayList<>();
    private final double[] prev, price, high, low, drift;

    public Demo(long seed) {
        random = new Random(seed);
        int n = 24;
        prev = new double[n]; price = new double[n]; high = new double[n]; low = new double[n]; drift = new double[n];
        for (int i = 0; i < n; i++) {
            stocks.add(new Stock("DEMO" + (i + 1)));
            prev[i] = 100 + random.nextInt(2400);
            drift[i] = (i % 2 == 0 ? 1 : -1) * (0.012 + random.nextDouble() * 0.025);
            price[i] = high[i] = low[i] = prev[i] * (1 + drift[i]);
        }
        tick();
    }

    public void tick() {
        for (int i = 0; i < price.length; i++) {
            price[i] *= 1 + random.nextGaussian() * 0.0022;
            high[i] = Math.max(high[i], price[i]);
            low[i] = Math.min(low[i], price[i]);
            double half = price[i] * 0.0001;
            Stock s = stocks.get(i);
            s.nse = new Quote(price[i], prev[i], high[i], low[i], price[i] - half, price[i] + half);
            double other = price[i] * (1 + random.nextGaussian() * 0.0002);
            s.bse = new Quote(other, prev[i], high[i], low[i], other - half * 2, other + half * 2);
        }
    }
}
