# SmartStock Rwanda - targeted fixes

This package keeps the existing app structure and focuses on the requested functionality.

## Changes made

1. Repaired the broken `MainActivity.onCreate` state setup. The uploaded source contained null declarations for `apiToken`, `accountEmail`, `shopName`, and `apiBaseUrl`, missing product/transaction state declarations, and placeholder nested `WelcomeScreen` declarations. The app now uses persisted Compose state, keeps the Welcome -> account -> Dashboard flow, and passes the existing Dashboard parameters.
2. Repaired the malformed `try/catch` in `DatabaseAccountPanel`, which prevented Kotlin parsing.
3. Product create/edit now accepts only a valid expiry date strictly later than the device's current date. Today and past dates are rejected. The server sync endpoint also rejects active products with missing, invalid, today, or past expiry dates.
4. Profit and loss are shown in separate Home sections. Losses are grouped by product and explain whether the cause was selling below buying cost or a recorded expired/damaged stock write-off. General operating expenses remain separate because they cannot reliably be attributed to one product.
5. Kept the existing MySQL `products` and `transactions` tables and push/pull synchronization. Local product/transaction changes are saved first; when signed in, the existing save flow starts synchronization.
6. Kept the existing expiry and low-stock notification receiver and daily schedule. Expiry notifications now focus on the next 1-7 days; restock alerts trigger when quantity is at or below minimum stock.
7. Kept the Home page Stock In and Stock Out actions.
8. Added Kinyarwanda and French translations for the new profit/loss and future-expiry messages.
9. Fixed a PHP syntax error in `auth/register.php` caused by the apostrophe in `owner's`, which prevented the registration endpoint from parsing.

## Backend setup

- Import `backend/database/schema.sql` into MySQL.
- Copy `backend/api/config.example.php` to `backend/api/config.php` on the XAMPP server and enter your own database credentials. `config.php` is intentionally not included because the uploaded project contained a database password.
- Put the `backend` folder under `C:\xampp\htdocs\smartstock\backend` (or adjust the API base URL accordingly).
- Start Apache and MySQL.

## Verification performed here

- All PHP files passed `php -l` syntax checks.
- Kotlin source passed a parser/syntax check (no parser errors reported).
- A full Android Gradle build could not be run in this environment because the project's Gradle 8.11.1 distribution was not cached and the environment could not reach `services.gradle.org`. Open the project in Android Studio, allow Gradle to download/sync, and run `app` on an emulator/device before treating it as fully verified.
