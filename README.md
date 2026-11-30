# SmartStock Rwanda

Android stock and sales manager for independent neighbourhood shops. The app keeps a working copy on the device so sales and stock changes remain available offline. A PHP API and MySQL database provide optional account login and shop synchronization.

## Run the Android app

Open this folder in Android Studio and run the `app` configuration on an Android emulator or device. Emulator API calls use `smartstock.atwebpages.com` to reach the development computer. For the backend setup and physical-device URL, see [backend/README.md](backend/README.md).

In the app, open **More → MySQL database account**, create the shop owner account or sign in, then choose **Sync now**. Existing local records are kept and merged with the server copy by product update time and transaction ID.

## Current scope

- Product registration and editing, stock-in, sales, write-offs, and transaction records
- A required expiry date strictly later than today for every newly saved or edited product
- Separate daily profit and loss summaries, with product-level reasons for recorded losses
- Daily notifications for products expiring within seven days and products at or below minimum stock
- Stock-in and stock-out actions from the Home page
- MySQL product and transaction storage through account-based synchronization
- Sales, inventory, reports, and recorded-sales demand forecasts
- Budget-prioritized replenishment suggestions
- English, Kinyarwanda, and French interface text
- Optional MySQL account and sync API

The current project is an Android app plus a PHP/MySQL backend. It does not yet include the separate web dashboard from the original proposal. Staff invitation flows and automatic conflict resolution for simultaneous offline edits also remain future work.
