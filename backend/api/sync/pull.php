<?php
require_once dirname(__DIR__) . '/bootstrap.php';
require_method('GET');
$pdo = db();
$session = authenticated_shop($pdo);
$shopId = (int)$session['shop_id'];
$stmt = $pdo->prepare('SELECT id,name,quantity,minimum_stock AS minimum,unit_cost AS unitCost,selling_price AS sellingPrice,
    supplier,COALESCE(DATE_FORMAT(expiry_date,"%Y-%m-%d"),"") AS expiry,stocked_at AS stockedAt,active,unit,
    market_price AS marketPrice,demand_14 AS demand14,client_updated_at AS updatedAt FROM products WHERE shop_id=? ORDER BY name');
$stmt->execute([$shopId]);
$products = $stmt->fetchAll();
foreach ($products as &$p) {
    $p['quantity']=(int)$p['quantity']; $p['minimum']=(int)$p['minimum']; $p['unitCost']=(int)$p['unitCost'];
    $p['sellingPrice']=(int)$p['sellingPrice']; $p['stockedAt']=(int)$p['stockedAt']; $p['active']=(bool)$p['active'];
    $p['marketPrice']=(int)$p['marketPrice']; $p['demand14']=(int)$p['demand14'];
    $p['updatedAt']=(int)$p['updatedAt'];
}
unset($p);
$stmt = $pdo->prepare('SELECT id,kind,product_name AS name,quantity AS qty,amount,cost,occurred_at AS time,product_id AS productId,unit
    FROM transactions WHERE shop_id=? ORDER BY occurred_at');
$stmt->execute([$shopId]);
$transactions = $stmt->fetchAll();
foreach ($transactions as &$t) {
    $t['qty']=(int)$t['qty']; $t['amount']=(int)$t['amount']; $t['cost']=(int)$t['cost']; $t['time']=(int)$t['time'];
}
unset($t);
$stmt = $pdo->prepare('SELECT starting_capital AS capital,purchasing_budget AS budget FROM shop_settings WHERE shop_id=?');
$stmt->execute([$shopId]);
$settings = $stmt->fetch() ?: ['capital'=>0,'budget'=>0];
$settings['capital']=(int)$settings['capital']; $settings['budget']=(int)$settings['budget'];
respond(200, ['success'=>true,'message'=>'Records loaded','products'=>$products,'transactions'=>$transactions,'settings'=>$settings,
    'shop'=>['id'=>$shopId,'shop_name'=>$session['shop_name'],'location'=>$session['location'],'role'=>$session['role']]]);
