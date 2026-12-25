import com.papertrader.*;
import java.util.*;

public class EngineTest {
    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        System.out.println("ok " + name);
    }
    static Stock stock(String n) { return new Stock(n); }
    static void price(Stock s, double p) { s.nse = new Quote(p, s.symbol.equals("UP") ? 980 : 1020, p + 30, p - 5, p - 0.05, p + 0.05); }

    static void run(String name, boolean up) {
        Engine e = new Engine(new Engine.Settings());
        Stock s = stock(name);
        List<Stock> all = new ArrayList<>(Collections.singletonList(s));
        double[] warm = up ? new double[]{1001, 1003, 1005, 1004, 1000, 1001} : new double[]{999, 997, 995, 996, 1000, 999};
        for (double p : warm) { price(s, p); e.step(all, 600, "10:00"); }
        check(s.position != null && s.position.isLong == up, name + " opens " + (up ? "a buy" : "a short sell"));
        price(s, up ? s.position.target + 0.1 : s.position.target - 0.1);
        e.step(all, 601, "10:01");
        Engine.Trade t = e.trades.get(0);
        double wanted = t.entry * t.qty * 0.003;
        check(t.reason.equals("Target hit") && t.net >= wanted - 0.01, name + " target leaves " + t.net + " after charges " + t.charges);
    }

    public static void main(String[] args) {
        Charges c = new Charges();
        // Rs 25,000 orders worked by hand.
        double buy = 20 + 25000 * 0.0000307 + 0.025, gst = buy * 0.18;
        check(Math.abs(c.order(true, 25000, false) - (buy + gst + 0.75)) < 1e-9, "buy charges");
        check(Math.abs(c.order(false, 25000, false) - (buy + gst + 6.25)) < 1e-9, "sell charges");
        System.out.println("round trip on 25000: " + (c.order(true, 25000, false) + c.order(false, 25000, false)));
        run("UP", true);
        run("DOWN", false);

        Engine e = new Engine(new Engine.Settings());
        Stock s = stock("UP");
        List<Stock> all = new ArrayList<>(Collections.singletonList(s));
        for (double p : new double[]{1001, 1003, 1005, 1004, 1000, 1001}) { price(s, p); e.step(all, 600, "10:00"); }
        price(s, 990); e.step(all, 601, "10:01");
        check(e.trades.get(0).reason.equals("Stop loss") && e.net < 0, "stop loss");

        e = new Engine(new Engine.Settings());
        s = stock("UP"); all = new ArrayList<>(Collections.singletonList(s));
        for (double p : new double[]{1001, 1003, 1005, 1004, 1000, 1001}) { price(s, p); e.step(all, 600, "10:00"); }
        e.step(all, Engine.SQUARE_OFF, "15:10");
        check(s.position == null && e.trades.get(0).reason.equals("End of day"), "square off");

        Demo d = new Demo(7);
        e = new Engine(new Engine.Settings());
        for (int i = 0; i < 600; i++) { e.step(d.stocks, 600, "10:00"); check0(e.openCount(d.stocks) <= 3); d.tick(); }
        check(e.trades.size() > 0, "demo makes trades: " + e.trades.size() + ", net " + e.net);
        check(e.movers(d.stocks).size() <= 15, "mover limit");
    }
    static void check0(boolean ok) { if (!ok) throw new AssertionError("too many open"); }
}
