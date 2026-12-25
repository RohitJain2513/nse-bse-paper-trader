# NSE BSE Paper Trader (Android)

Paper trades intraday moves in NSE and BSE shares. It cannot place real orders.
This is momentum trading, not arbitrage, and it can lose money.

## Install
Open **Releases** on this repository's GitHub page, tap `nse-paper-trader.apk`, and install it.
If a newer build will not install over an older one, uninstall the old app first.

## Live prices
1. You need an Upstox account.
2. Open https://account.upstox.com/developer/apps, choose **Analytics**, then **Generate Token**.
3. Paste it into the app's Settings, then press **Start live** during market hours.

The token is read-only. Keep it private and never commit it to this repository.
**Start demo** uses made-up prices and needs no token. Demo results say nothing about real profit.

## Rules
- Scans the watchlist (default: large, liquid shares) and ranks gainers and losers by day range.
- Gainer: buys after a dip turns upward. Loser: sells short after a bounce turns downward.
- Exits at the target (profit after charges), the stop loss, or 15:10 IST.
- New trades only between 09:20 and 14:45. No leverage.
- Enters on whichever of NSE or BSE has the smaller buy/sell gap, and exits on the same one.
- Stops entering after the daily loss limit, until you press Start again.
- Keep the app on screen; leaving it stops the session and closes open trades at the last price.

## Charges assumed (edit `Charges.java` for your broker)
Brokerage 0.1% up to Rs 20 per order, STT 0.025% on sells, exchange 0.00307% NSE / 0.00375% BSE,
SEBI 0.0001%, stamp 0.003% on buys, GST 18% on brokerage, exchange and SEBI charges.
Income tax is only a rough estimate. Ask a tax professional.

## Not modelled
Slippage beyond the best price, order size at that price, partial fills, short-sale restrictions.
