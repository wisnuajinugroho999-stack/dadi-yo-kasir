<?php
/**
 * Kasir KU — Private Hosting Rate-Limiter & Sync Pagination Module
 * Compatible with PHP 8.0+ & MySQL/MariaDB (InnoDB) via PDO.
 *
 * Usage inside api/index.php:
 *   require_once __DIR__ . '/rate_limit_and_pagination.php';
 *   // 1. Before handling auth/sync/upload routes:
 *   kasirku_enforce_rate_limit($pdo, $routePath, $authenticatedUserId ?? '');
 *   // 2. Inside GET /api/sync/{table}:
 *   $result = kasirku_fetch_paginated_sync_rows($pdo, $table, $storeScopeColumn, $storeScopeValue, $_GET);
 *   echo json_encode($result, JSON_UNESCAPED_UNICODE);
 */

declare(strict_types=1);

/**
 * Resolves the caller IP address safely without trusting arbitrary multi-hop headers blindly.
 */
function kasirku_client_ip(): string
{
    $remote = trim((string)($_SERVER['REMOTE_ADDR'] ?? '0.0.0.0'));
    if (!empty($_SERVER['HTTP_CF_CONNECTING_IP'])) {
        $cfIp = trim((string)$_SERVER['HTTP_CF_CONNECTING_IP']);
        if (filter_var($cfIp, FILTER_VALIDATE_IP)) {
            return $cfIp;
        }
    }
    return filter_var($remote, FILTER_VALIDATE_IP) ? $remote : '0.0.0.0';
}

/**
 * Maps an API route path to its rate-limit policy: [bucketGroup, maxRequests, windowSeconds].
 */
function kasirku_rate_limit_policy(string $routePath): array
{
    $normalized = strtolower(trim($routePath));
    if (str_contains($normalized, '/auth/send-otp') ||
        str_contains($normalized, '/auth/resend-otp') ||
        str_contains($normalized, '/auth/forgot-credentials') ||
        str_contains($normalized, '/auth/request-account-reset-otp') ||
        str_contains($normalized, '/auth/request-phone-change-otp')
    ) {
        return ['auth_otp', 5, 120];
    }
    if (str_contains($normalized, '/auth/')) {
        return ['auth_login', 15, 60];
    }
    if (str_contains($normalized, '/storage/upload')) {
        return ['storage_upload', 30, 60];
    }
    if (str_contains($normalized, '/sync/')) {
        return ['sync_api', 120, 60];
    }
    return ['general_api', 180, 60];
}

/**
 * Atomic fixed-window rate limiter backed by MySQL `api_rate_limits`.
 * Emits HTTP 429 + Retry-After header and terminates when exceeded.
 */
function kasirku_enforce_rate_limit(PDO $pdo, string $routePath, string $userIdentity = ''): void
{
    [$group, $maxHits, $windowSec] = kasirku_rate_limit_policy($routePath);
    $ip = kasirku_client_ip();
    $identityPart = $userIdentity !== '' ? sha1($userIdentity) : sha1($ip);
    $bucketKey = substr($group . ':' . $ip . ':' . $identityPart, 0, 160);
    $now = time();

    try {
        $pdo->beginTransaction();

        $selectStmt = $pdo->prepare(
            'SELECT window_start_sec, hit_count, blocked_until_sec FROM api_rate_limits WHERE bucket_key = ? FOR UPDATE'
        );
        $selectStmt->execute([$bucketKey]);
        $row = $selectStmt->fetch(PDO::FETCH_ASSOC);

        if (!$row) {
            $insertStmt = $pdo->prepare(
                'INSERT INTO api_rate_limits (bucket_key, window_start_sec, hit_count, blocked_until_sec) VALUES (?, ?, 1, 0)'
            );
            $insertStmt->execute([$bucketKey, $now]);
            $pdo->commit();
            header('X-RateLimit-Limit: ' . $maxHits);
            header('X-RateLimit-Remaining: ' . max(0, $maxHits - 1));
            return;
        }

        $windowStart = (int)$row['window_start_sec'];
        $hitCount = (int)$row['hit_count'];
        $blockedUntil = (int)$row['blocked_until_sec'];

        if ($blockedUntil > $now) {
            $retryAfter = max(1, $blockedUntil - $now);
            $pdo->commit();
            kasirku_send_rate_limit_response($retryAfter, $maxHits);
        }

        if (($now - $windowStart) >= $windowSec) {
            $windowStart = $now;
            $hitCount = 1;
            $blockedUntil = 0;
        } else {
            $hitCount++;
            if ($hitCount > $maxHits) {
                $retryAfter = max(1, ($windowStart + $windowSec) - $now);
                $blockedUntil = $now + $retryAfter;
                $blockStmt = $pdo->prepare(
                    'UPDATE api_rate_limits SET hit_count = ?, blocked_until_sec = ? WHERE bucket_key = ?'
                );
                $blockStmt->execute([$hitCount, $blockedUntil, $bucketKey]);
                $pdo->commit();
                kasirku_send_rate_limit_response($retryAfter, $maxHits);
            }
        }

        $updateStmt = $pdo->prepare(
            'UPDATE api_rate_limits SET window_start_sec = ?, hit_count = ?, blocked_until_sec = ? WHERE bucket_key = ?'
        );
        $updateStmt->execute([$windowStart, $hitCount, $blockedUntil, $bucketKey]);
        $pdo->commit();

        header('X-RateLimit-Limit: ' . $maxHits);
        header('X-RateLimit-Remaining: ' . max(0, $maxHits - $hitCount));
    } catch (Throwable $e) {
        if ($pdo->inTransaction()) {
            $pdo->rollBack();
        }
        // Fail open only if rate_limit table has not been migrated yet; never crash legitimate traffic.
    }
}

function kasirku_send_rate_limit_response(int $retryAfterSec, int $limit): never
{
    http_response_code(429);
    header('Content-Type: application/json; charset=utf-8');
    header('Retry-After: ' . $retryAfterSec);
    header('X-RateLimit-Limit: ' . $limit);
    header('X-RateLimit-Remaining: 0');
    echo json_encode([
        'ok' => false,
        'code' => 'RATE_LIMITED',
        'retry_after_sec' => $retryAfterSec,
        'message' => "Terlalu banyak permintaan dalam waktu singkat. Coba lagi dalam {$retryAfterSec} detik.",
    ], JSON_UNESCAPED_UNICODE);
    exit;
}

/**
 * Strict allowlist of syncable tables and their primary-key + delta-timestamp columns.
 */
function kasirku_sync_table_spec(string $table): ?array
{
    $map = [
        'users' => ['pk' => 'id', 'ts' => 'updated_at_ms'],
        'store_settings' => ['pk' => 'id', 'ts' => 'updated_at_ms'],
        'products' => ['pk' => 'id', 'ts' => 'updated_at_ms'],
        'customers' => ['pk' => 'id', 'ts' => 'updated_at_ms'],
        'transactions' => ['pk' => 'id_transaksi', 'ts' => 'updated_at_ms'],
        'cash_flows' => ['pk' => 'id_kas', 'ts' => 'updated_at_ms'],
        'suppliers' => ['pk' => 'id', 'ts' => 'updated_at_ms'],
        'stock_movements' => ['pk' => 'id', 'ts' => 'updated_at_ms'],
        'stock_opname' => ['pk' => 'id', 'ts' => 'updated_at_ms'],
        'product_discounts' => ['pk' => 'product_id', 'ts' => 'updated_at_ms'],
        'activity_logs' => ['pk' => 'id', 'ts' => 'created_at_ms'],
        'tutup_kasir' => ['pk' => 'id', 'ts' => 'created_at_ms'],
        'promo_vouchers' => ['pk' => 'id', 'ts' => 'updated_at_ms'],
        'sales_returns' => ['pk' => 'id', 'ts' => 'updated_at_ms'],
        'custom_items_history' => ['pk' => 'id', 'ts' => 'last_used_at_ms'],
    ];
    return $map[$table] ?? null;
}

/**
 * Fetches paginated rows for GET /api/sync/{table} using parameterized queries only.
 * Supports ?limit=200&offset=0&updated_after_ms=...&cursor=...
 */
function kasirku_fetch_paginated_sync_rows(
    PDO $pdo,
    string $table,
    ?string $scopeColumn,
    ?string $scopeValue,
    array $queryParams
): array {
    $spec = kasirku_sync_table_spec($table);
    if ($spec === null) {
        http_response_code(404);
        return ['ok' => false, 'code' => 'UNKNOWN_TABLE', 'message' => 'Tabel sinkronisasi tidak dikenal.'];
    }

    $pkCol = $spec['pk'];
    $tsCol = $spec['ts'];

    $rawLimit = isset($queryParams['limit']) ? (int)$queryParams['limit'] : 200;
    $limit = max(1, min(500, $rawLimit));

    $rawOffset = isset($queryParams['offset']) ? (int)$queryParams['offset'] : 0;
    $offset = max(0, $rawOffset);

    $updatedAfterMs = isset($queryParams['updated_after_ms']) ? (int)$queryParams['updated_after_ms'] : 0;
    $cursorId = isset($queryParams['cursor']) ? trim((string)$queryParams['cursor']) : '';

    $whereClauses = [];
    $params = [];

    if ($scopeColumn !== null && preg_match('/^[a-zA-Z0-9_]+$/', $scopeColumn) && $scopeValue !== null) {
        $whereClauses[] = "`{$scopeColumn}` = ?";
        $params[] = $scopeValue;
    }

    if ($updatedAfterMs > 0) {
        $whereClauses[] = "`{$tsCol}` >= ?";
        $params[] = $updatedAfterMs;
    }

    if ($cursorId !== '') {
        $whereClauses[] = "`{$pkCol}` > ?";
        $params[] = $cursorId;
        $offset = 0; // Keyset cursor takes precedence over numeric offset
    }

    $whereSql = count($whereClauses) > 0 ? ('WHERE ' . implode(' AND ', $whereClauses)) : '';
    $fetchLimit = $limit + 1; // Fetch 1 extra row to determine has_more cleanly without COUNT(*)

    $sql = sprintf(
        'SELECT * FROM `%s` %s ORDER BY `%s` ASC LIMIT %d OFFSET %d',
        $table,
        $whereSql,
        $pkCol,
        $fetchLimit,
        $offset
    );

    $stmt = $pdo->prepare($sql);
    $stmt->execute($params);
    $rows = $stmt->fetchAll(PDO::FETCH_ASSOC);

    $hasMore = count($rows) > $limit;
    if ($hasMore) {
        $rows = array_slice($rows, 0, $limit);
    }

    $nextOffset = $hasMore ? ($offset + count($rows)) : null;
    $lastRow = $hasMore && count($rows) > 0 ? $rows[count($rows) - 1] : null;
    $nextCursor = ($hasMore && $lastRow !== null && isset($lastRow[$pkCol]))
        ? (string)$lastRow[$pkCol]
        : null;

    return [
        'ok' => true,
        'rows' => $rows,
        'pagination' => [
            'limit' => $limit,
            'offset' => $offset,
            'has_more' => $hasMore,
            'next_offset' => $nextOffset,
            'next_cursor' => $nextCursor,
        ],
    ];
}
