# SmartStock Rwanda MySQL API

The Android app stays usable offline and stores its working copy on the device. The API provides accounts, shop ownership, and push/pull synchronization to MySQL. Passwords are stored as PHP password hashes; API tokens are random and only their SHA-256 hashes are stored.

## Local development setup (XAMPP / Apache + PHP + MySQL)

1. Start Apache and MySQL in XAMPP.
2. Import `database/schema.sql` in phpMyAdmin or run it with the MySQL client.
3. Copy `api/config.example.php` to `api/config.php`, then set the database user and password. Create a dedicated MySQL user and grant it access only to `smartstock_rwanda`.
4. Place the `backend` folder under the Apache document root, for example `C:\xampp\htdocs\smartstock\backend`.
5. For Android Emulator, the default API base address is `http://smartstock.atwebpages.com/backend/api/`. For a physical phone, set the base address to the computer's LAN IP, for example `http://192.168.1.20/smartstock/backend/api/`.
6. To override the address, add `SMARTSTOCK_API_BASE_URL=http://YOUR_HOST/smartstock/backend/api/` to the project's ignored `local.properties`, then rebuild. Do not use `localhost` from a phone or emulator.
7. Open the app, tap **Next**, then create an owner account or sign in. After authentication, use **Sync now** from the account/sync area. Inventory actions also save locally and start synchronization when signed in. The first successful sync uploads local inventory; later syncs push local changes and download the shop copy.

The local HTTP address is for development only. For deployment, use HTTPS, restrict CORS to the actual clients, protect `config.php` at the web server level, and keep database credentials out of source control. PHP 8.1+, PDO MySQL, and `mbstring` are required.

For a local MySQL server, create the API account (replace the password with a strong one) before placing those same values in `config.php`:

```sql
CREATE USER 'smartstock_api'@'localhost' IDENTIFIED BY 'use-a-long-random-password';
GRANT SELECT, INSERT, UPDATE, DELETE ON smartstock_rwanda.* TO 'smartstock_api'@'localhost';
FLUSH PRIVILEGES;
```

## API

- `POST auth/register.php`: creates a shop owner account and returns a bearer token.
- `POST auth/login.php`: verifies credentials and returns a bearer token.
- `POST sync/push.php`: writes products, transaction IDs, shop name, and financial settings in one database transaction.
- `GET sync/pull.php`: returns the authenticated shop's products, transaction history, and settings.

Every sync request is scoped to the shop assigned to the authenticated account. Employee roles are represented in the schema for future invitations; account registration currently creates owners only.

Sync uses a simple offline-first policy: push local records, then pull the server copy. Avoid editing the same shop from multiple devices while offline; there is no field-level conflict resolution yet.
