<?php

declare(strict_types=1);

require_once dirname(__DIR__) . '/bootstrap.php';

require_method('POST');

$body = request_json();

$name = trim((string)($body['full_name'] ?? ''));
$email = strtolower(trim((string)($body['email'] ?? '')));
$shopName = trim((string)($body['shop_name'] ?? ''));
$location = trim((string)($body['location'] ?? ''));
$password = (string)($body['password'] ?? '');
$confirmPassword = (string)($body['confirm_password'] ?? '');

// Validate required fields
if ($name === '') {
    respond(422, [
        'success' => false,
        'message' => "Please enter the owner's full name."
    ]);
}

if ($shopName === '') {
    respond(422, [
        'success' => false,
        'message' => 'Please enter the shop name.'
    ]);
}

if (!filter_var($email, FILTER_VALIDATE_EMAIL)) {
    respond(422, [
        'success' => false,
        'message' => 'Please enter a valid email address.'
    ]);
}

if (strlen($password) < 8) {
    respond(422, [
        'success' => false,
        'message' => 'Password must contain at least 8 characters.'
    ]);
}

if ($password !== $confirmPassword) {
    respond(422, [
        'success' => false,
        'message' => 'Password and confirmation password do not match.'
    ]);
}

try {

    $pdo = db();

    $pdo->beginTransaction();

    // Create owner account
    $stmt = $pdo->prepare(
        'INSERT INTO users (full_name, email, password_hash)
         VALUES (?, ?, ?)'
    );

    $stmt->execute([
        $name,
        $email,
        password_hash($password, PASSWORD_DEFAULT)
    ]);

    $userId = (int)$pdo->lastInsertId();

    // Create shop
    $stmt = $pdo->prepare(
        'INSERT INTO shops (shop_name, location)
         VALUES (?, ?)'
    );

    $stmt->execute([
        $shopName,
        $location
    ]);

    $shopId = (int)$pdo->lastInsertId();

    // Assign owner to shop
    $stmt = $pdo->prepare(
        "INSERT INTO shop_users (shop_id, user_id, role)
         VALUES (?, ?, 'owner')"
    );

    $stmt->execute([
        $shopId,
        $userId
    ]);

    // Create shop settings
    $stmt = $pdo->prepare(
        'INSERT INTO shop_settings (shop_id) VALUES (?)'
    );

    $stmt->execute([$shopId]);

    // Generate authentication token
    $token = issue_token($pdo, $userId);

    $pdo->commit();

    respond(201, [
        'success' => true,
        'message' => 'Account created successfully.',
        'token' => $token,

        'user' => [
            'id' => $userId,
            'full_name' => $name,
            'email' => $email
        ],

        'shop' => [
            'id' => $shopId,
            'shop_name' => $shopName,
            'location' => $location,
            'role' => 'owner'
        ],

        'user_id' => $userId,
        'shop_id' => $shopId
    ]);

} catch (PDOException $e) {

    if ($pdo->inTransaction()) {
        $pdo->rollBack();
    }

    if ($e->getCode() === '23000') {
        respond(409, [
            'success' => false,
            'message' => 'An account with this email already exists.'
        ]);
    }

    error_log('SmartStock registration error: ' . $e->getMessage());

    respond(500, [
        'success' => false,
        'message' => 'Database error. Could not create the account.'
    ]);

} catch (Throwable $e) {

    if (isset($pdo) && $pdo->inTransaction()) {
        $pdo->rollBack();
    }

    error_log('SmartStock registration error: ' . $e->getMessage());

    respond(500, [
        'success' => false,
        'message' => 'An unexpected server error occurred.'
    ]);
}