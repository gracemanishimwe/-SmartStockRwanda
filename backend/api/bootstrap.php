<?php
declare(strict_types=1);

function respond(int $status, array $data): never {
    http_response_code($status);
    header('Content-Type: application/json; charset=utf-8');
    echo json_encode($data, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    exit;
}

function request_json(): array {
    $body = json_decode(file_get_contents('php://input') ?: '', true);
    if (!is_array($body)) respond(400, ['success' => false, 'message' => 'Invalid JSON request']);
    return $body;
}

function db(): PDO {
    static $pdo = null;
    if ($pdo instanceof PDO) return $pdo;
    $file = __DIR__ . '/config.php';
    if (!is_file($file)) respond(500, ['success' => false, 'message' => 'API is not configured; create config.php from config.example.php']);
    $c = require $file;
    $dsn = 'mysql:host=' . $c['db_host'] . ';dbname=' . $c['db_name'] . ';charset=utf8mb4';
    try {
        $pdo = new PDO($dsn, $c['db_user'], $c['db_password'], [
            PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
            PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
            PDO::ATTR_EMULATE_PREPARES => false,
        ]);
    } catch (Throwable $e) {
        error_log('SmartStock database connection failed: ' . $e->getMessage());
        respond(503, ['success' => false, 'message' => 'Database is temporarily unavailable']);
    }
    return $pdo;
}

function require_method(string $method): void {
    if (($_SERVER['REQUEST_METHOD'] ?? '') !== $method) {
        header('Allow: ' . $method);
        respond(405, ['success' => false, 'message' => 'Method not allowed']);
    }
}

function issue_token(PDO $pdo, int $userId): string {
    $token = bin2hex(random_bytes(32));
    $days = (int)((require __DIR__ . '/config.php')['token_days'] ?? 30);
    $expiresAt = (new DateTimeImmutable('now', new DateTimeZone('UTC')))
        ->modify('+' . max(1, $days) . ' days')->format('Y-m-d H:i:s');
    $stmt = $pdo->prepare('INSERT INTO api_tokens (user_id, token_hash, expires_at) VALUES (?, ?, ?)');
    $stmt->execute([$userId, hash('sha256', $token), $expiresAt]);
    return $token;
}

function authenticated_shop(PDO $pdo): array {
    $header = $_SERVER['HTTP_AUTHORIZATION'] ?? '';
    if (!preg_match('/^Bearer\s+([a-f0-9]{64})$/i', $header, $matches)) respond(401, ['success' => false, 'message' => 'Sign in to continue']);
    $stmt = $pdo->prepare('SELECT u.id AS user_id, u.full_name, u.email, s.id AS shop_id, s.shop_name, s.location, su.role
        FROM api_tokens t JOIN users u ON u.id=t.user_id
        JOIN shop_users su ON su.user_id=u.id JOIN shops s ON s.id=su.shop_id
        WHERE t.token_hash=? AND t.expires_at > UTC_TIMESTAMP() LIMIT 1');
    $stmt->execute([hash('sha256', $matches[1])]);
    $session = $stmt->fetch();
    if (!$session) respond(401, ['success' => false, 'message' => 'Session expired; sign in again']);
    return $session;
}

header('Access-Control-Allow-Origin: *');
header('Access-Control-Allow-Headers: Content-Type, Authorization');
header('Access-Control-Allow-Methods: GET, POST, OPTIONS');
if (($_SERVER['REQUEST_METHOD'] ?? '') === 'OPTIONS') { http_response_code(204); exit; }
