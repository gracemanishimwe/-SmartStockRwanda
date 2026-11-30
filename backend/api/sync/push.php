<?php
require_once dirname(__DIR__) . '/bootstrap.php';
require_method('POST');
$pdo = db();
$session = authenticated_shop($pdo);
$body = request_json();
$products = $body['products'] ?? null;
$transactions = $body['transactions'] ?? null;
if (!is_array($products) || !is_array($transactions) || count($products) > 5000 || count($transactions) > 50000) {
    respond(422, ['success'=>false,'message'=>'Invalid inventory data or request too large']);
}

// Validate product dates before opening the transaction. New products must have
// a real expiry date strictly in the future. Existing products may have a date
// that has naturally passed; otherwise an expired item would block all syncing.
$shopId = (int)$session['shop_id'];
$today = new DateTimeImmutable('today', new DateTimeZone('Africa/Kigali'));
$existingStmt = $pdo->prepare('SELECT 1 FROM products WHERE shop_id = ? AND id = ? LIMIT 1');
foreach ($products as $index => $p) {
    if (!is_array($p)) {
        respond(422, ['success'=>false,'message'=>'Invalid product data at row '.($index + 1)]);
    }
    $productId = trim((string)($p['id'] ?? ''));
    $productName = trim((string)($p['name'] ?? ''));
    if ($productId === '' || $productName === '') {
        respond(422, ['success'=>false,'message'=>'Every product must have an ID and product name.']);
    }

    $existingStmt->execute([$shopId, $productId]);
    $isExistingProduct = (bool)$existingStmt->fetchColumn();
    $expiry = trim((string)($p['expiry'] ?? ''));

    if ($expiry === '') {
        if (!$isExistingProduct) {
            respond(422, ['success'=>false,'message'=>'Product "'.mb_substr($productName, 0, 100).'" was not saved: enter a future expiry date.']);
        }
        continue;
    }

    $date = DateTimeImmutable::createFromFormat('!Y-m-d', $expiry, new DateTimeZone('Africa/Kigali'));
    $dateErrors = DateTimeImmutable::getLastErrors();
    $validDate = $date !== false
        && ($dateErrors === false || ($dateErrors['warning_count'] === 0 && $dateErrors['error_count'] === 0))
        && $date->format('Y-m-d') === $expiry;
    if (!$validDate) {
        respond(422, ['success'=>false,'message'=>'Product "'.mb_substr($productName, 0, 100).'" was not saved: enter a valid YYYY-MM-DD expiry date.']);
    }
    if (!$isExistingProduct && $date <= $today) {
        respond(422, ['success'=>false,'message'=>'Product "'.mb_substr($productName, 0, 100).'" was not saved: expiry date must be after today.']);
    }
}
$savedProductCount = 0;
try {
    $pdo->beginTransaction();
    $productSql = 'INSERT INTO products (id,shop_id,name,quantity,minimum_stock,unit_cost,selling_price,supplier,expiry_date,stocked_at,active,unit,market_price,demand_14,client_updated_at)
        VALUES (:id,:shop_id,:name,:quantity,:minimum_stock,:unit_cost,:selling_price,:supplier,:expiry_date,:stocked_at,:active,:unit,:market_price,:demand_14,:client_updated_at)
        ON DUPLICATE KEY UPDATE name=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(name),name),
        quantity=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(quantity),quantity),
        minimum_stock=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(minimum_stock),minimum_stock),
        unit_cost=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(unit_cost),unit_cost),
        selling_price=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(selling_price),selling_price),
        supplier=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(supplier),supplier),
        expiry_date=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(expiry_date),expiry_date),
        stocked_at=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(stocked_at),stocked_at),
        active=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(active),active),
        unit=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(unit),unit),
        market_price=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(market_price),market_price),
        demand_14=IF(VALUES(client_updated_at)>=client_updated_at,VALUES(demand_14),demand_14),
        client_updated_at=GREATEST(client_updated_at,VALUES(client_updated_at))';
    $productStmt = $pdo->prepare($productSql);
    foreach ($products as $p) {
        $expiry = trim((string)$p['expiry']);
        $productStmt->execute([
            ':id'=>(string)$p['id'], ':shop_id'=>$shopId, ':name'=>mb_substr(trim((string)$p['name']),0,160),
            ':quantity'=>max(0,(int)($p['quantity'] ?? 0)), ':minimum_stock'=>max(0,(int)($p['minimum'] ?? 0)),
            ':unit_cost'=>max(0,(int)($p['unitCost'] ?? 0)), ':selling_price'=>max(0,(int)($p['sellingPrice'] ?? 0)),
            ':supplier'=>mb_substr(trim((string)($p['supplier'] ?? '')),0,160),
            ':expiry_date'=>$expiry !== '' ? $expiry : null,
            ':stocked_at'=>(int)($p['stockedAt'] ?? 0), ':active'=>!empty($p['active']) ? 1 : 0,
            ':unit'=>mb_substr(trim((string)($p['unit'] ?? 'pieces')),0,40), ':market_price'=>max(0,(int)($p['marketPrice'] ?? 0)),
            ':demand_14'=>max(0,(int)($p['demand14'] ?? 0)), ':client_updated_at'=>max(0,(int)($p['updatedAt'] ?? 0)),
        ]);
        $savedProductCount++;
    }

    $txStmt = $pdo->prepare('INSERT IGNORE INTO transactions (id,shop_id,kind,product_id,product_name,quantity,amount,cost,unit,occurred_at)
        VALUES (:id,:shop_id,:kind,:product_id,:product_name,:quantity,:amount,:cost,:unit,:occurred_at)');
    foreach ($transactions as $t) {
        if (!is_array($t) || empty($t['id'])) continue;
        $txStmt->execute([
            ':id'=>(string)$t['id'], ':shop_id'=>$shopId, ':kind'=>mb_substr((string)($t['kind'] ?? 'other'),0,24),
            ':product_id'=>mb_substr((string)($t['productId'] ?? ''),0,36), ':product_name'=>mb_substr((string)($t['name'] ?? ''),0,160),
            ':quantity'=>(int)($t['qty'] ?? 0), ':amount'=>(int)($t['amount'] ?? 0), ':cost'=>(int)($t['cost'] ?? 0),
            ':unit'=>mb_substr((string)($t['unit'] ?? 'units'),0,40), ':occurred_at'=>(int)($t['time'] ?? 0),
        ]);
    }
    $settings = $pdo->prepare('INSERT INTO shop_settings (shop_id,starting_capital,purchasing_budget) VALUES (?,?,?) ON DUPLICATE KEY UPDATE starting_capital=VALUES(starting_capital),purchasing_budget=VALUES(purchasing_budget)');
    $settings->execute([$shopId,max(0,(int)($body['capital'] ?? 0)),max(0,(int)($body['budget'] ?? 0))]);
    if (isset($body['shop_name']) && trim((string)$body['shop_name']) !== '') {
        $pdo->prepare('UPDATE shops SET shop_name=? WHERE id=?')->execute([mb_substr(trim((string)$body['shop_name']),0,160),$shopId]);
    }
    $pdo->commit();
    respond(200, ['success'=>true,'message'=>'Products and records saved to MySQL','product_count'=>$savedProductCount,'transaction_count'=>count($transactions)]);
} catch (Throwable $e) {
    if ($pdo->inTransaction()) $pdo->rollBack();
    error_log('SmartStock sync push failed: ' . $e->getMessage());
    respond(500, ['success'=>false,'message'=>'Could not save records to the database. Check the server PHP error log.']);
}
