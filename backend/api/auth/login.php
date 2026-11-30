<?php
declare(strict_types=1);

require_once dirname(__DIR__) . '/bootstrap.php';
require_method('POST');
$body = request_json();
$email = strtolower(trim((string)($body['email'] ?? '')));
$password = (string)($body['password'] ?? '');

if ($email === '' || !filter_var($email, FILTER_VALIDATE_EMAIL)) {
    respond(422, ['success' => false, 'message' => 'Please enter a valid email address.']);
}
if ($password === '') {
    respond(422, ['success' => false, 'message' => 'Please enter your password.']);
}

try {
    $pdo = db();
    $stmt = $pdo->prepare('SELECT id, full_name, email, password_hash FROM users WHERE LOWER(email) = ? LIMIT 1');
    $stmt->execute([$email]);
    $user = $stmt->fetch(PDO::FETCH_ASSOC);

    if (!$user || !password_verify($password, (string)$user['password_hash'])) {
        respond(401, ['success' => false, 'message' => 'Email or password is incorrect. Check the account email and password, then try again.']);
    }

    $stmt = $pdo->prepare('SELECT s.id, s.shop_name, s.location, su.role
        FROM shops s INNER JOIN shop_users su ON su.shop_id = s.id
        WHERE su.user_id = ? ORDER BY s.id ASC LIMIT 1');
    $stmt->execute([(int)$user['id']]);
    $shop = $stmt->fetch(PDO::FETCH_ASSOC);
    if (!$shop) {
        respond(403, ['success' => false, 'message' => 'This account has no shop assigned. Please contact the administrator.']);
    }

    $token = issue_token($pdo, (int)$user['id']);
    respond(200, [
        'success' => true,
        'message' => 'Login successful.',
        'token' => $token,
        'user' => ['id' => (int)$user['id'], 'full_name' => $user['full_name'], 'email' => $user['email']],
        'shop' => ['id' => (int)$shop['id'], 'shop_name' => $shop['shop_name'], 'location' => $shop['location'], 'role' => $shop['role']],
        'user_id' => (int)$user['id'],
        'shop_id' => (int)$shop['id']
    ]);
} catch (Throwable $e) {
    error_log('SmartStock login error: ' . $e->getMessage());
    respond(500, ['success' => false, 'message' => 'A server error occurred during login. Check the server PHP error log.']);
}
