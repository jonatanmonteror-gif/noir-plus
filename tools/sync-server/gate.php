<?php
/**
 * Noir+ · permiso por aparato.
 *
 * - La app pregunta al abrirse: ¿este aparato puede usar Noir+?
 * - Un aparato nuevo queda «pendiente» y te llega un email con «Permitir» y «Bloquear».
 * - Los aparatos que ya usaban la app antes de esta versión se aprueban solos (y también te avisa, por si quieres bloquear alguno).
 * - Los enlaces del email van firmados con una clave secreta que solo está en config.php (no se sube al repositorio).
 *
 * config.php (en esta misma carpeta, NO en GitHub):
 *   <?php const ADMIN_EMAIL = 'tu@correo'; const SECRET = '…64 caracteres al azar…'; const FROM = 'noir@tudominio';
 */
require __DIR__ . '/config.php';

const APP_KEY = 'noirplus-sync-v1';

$dir = __DIR__ . '/data';
if (!is_dir($dir)) {
    mkdir($dir, 0700, true);
    file_put_contents($dir . '/.htaccess', "Require all denied\nDeny from all\n");
    file_put_contents($dir . '/index.html', '');
}
$file = "$dir/gate.json";

function sign(string $what): string { return substr(hash_hmac('sha256', $what, SECRET), 0, 32); }
function self_url(): string { return 'https://' . $_SERVER['HTTP_HOST'] . strtok($_SERVER['REQUEST_URI'], '?'); }
function link_for(string $action, string $dev = ''): string {
    return self_url() . '?a=' . $action . ($dev !== '' ? '&d=' . rawurlencode($dev) : '') . '&k=' . sign("$action|$dev");
}
function h($s) { return htmlspecialchars((string)$s, ENT_QUOTES, 'UTF-8'); }

/** Ubicación aproximada de una IP (ciudad, provincia, país y compañía de internet). Solo orientativa. */
function geo(string $ip): array {
    if ($ip === '' || !filter_var($ip, FILTER_VALIDATE_IP, FILTER_FLAG_NO_PRIV_RANGE | FILTER_FLAG_NO_RES_RANGE)) return [];
    $ctx = stream_context_create(['http' => ['timeout' => 4]]);
    $j = @file_get_contents('http://ip-api.com/json/' . rawurlencode($ip) . '?fields=status,country,regionName,city,isp,org,hosting,mobile&lang=es', false, $ctx);
    $g = $j ? json_decode($j, true) : null;
    if (!is_array($g) || ($g['status'] ?? '') !== 'success') return [];
    unset($g['status']);
    return $g;
}

function geo_text(array $d): string {
    $g = $d['geo'] ?? [];
    if (!$g) return '';
    $place = implode(', ', array_filter([$g['city'] ?? '', $g['regionName'] ?? '', $g['country'] ?? '']));
    $net = $g['isp'] ?? ($g['org'] ?? '');
    $kind = !empty($g['hosting']) ? ' · ⚠️ servidor o centro de datos (no es una casa)' : (!empty($g['mobile']) ? ' · datos móviles' : '');
    return 'Ubicación aproximada: <b>' . h($place) . '</b><br>Internet: ' . h($net) . h($kind) . '<br>';
}

/** Lee y escribe el registro de aparatos con bloqueo (dos peticiones a la vez no se pisan). */
function with_db(string $file, callable $fn) {
    $fp = fopen($file, 'c+');
    if (!$fp) { http_response_code(500); exit; }
    flock($fp, LOCK_EX);
    $raw = stream_get_contents($fp);
    $db = $raw ? json_decode($raw, true) : null;
    if (!is_array($db)) $db = ['devices' => []];
    $out = $fn($db);
    ftruncate($fp, 0); rewind($fp); fwrite($fp, json_encode($db, JSON_UNESCAPED_UNICODE | JSON_PRETTY_PRINT)); fflush($fp);
    flock($fp, LOCK_UN); fclose($fp);
    return $out;
}

function mail_admin(string $subject, string $html) {
    $headers = "MIME-Version: 1.0\r\nContent-Type: text/html; charset=UTF-8\r\nFrom: Noir+ <" . FROM . ">\r\n";
    @mail(ADMIN_EMAIL, '=?UTF-8?B?' . base64_encode($subject) . '?=', $html, $headers);
}

function device_card(string $id, array $d): string {
    $kinds = ['tv' => 'Tele', 'movil' => 'Móvil', 'windows' => 'Windows'];
    return '<p style="font:15px sans-serif;line-height:1.5">'
        . '<b>' . h($d['name'] ?? 'Aparato') . '</b> · ' . h($kinds[$d['kind'] ?? ''] ?? ($d['kind'] ?? '')) . '<br>'
        . 'Usuario de la lista: <b>' . h($d['user'] ?? '—') . '</b><br>'
        . geo_text($d)
        . 'IP: ' . h($d['ip'] ?? '') . ' · Versión: ' . h($d['ver'] ?? '') . '<br>'
        . 'Primera vez: ' . date('d/m/Y H:i', (int)($d['first'] ?? time())) . '</p>';
}

function button(string $url, string $label, string $bg): string {
    return '<a href="' . h($url) . '" style="display:inline-block;padding:12px 22px;margin:4px 8px 4px 0;border-radius:24px;background:'
        . $bg . ';color:#fff;font:600 15px sans-serif;text-decoration:none">' . h($label) . '</a>';
}

// ───────────── Enlaces del email (tú) ─────────────
if (isset($_GET['a'])) {
    header('Content-Type: text/html; charset=utf-8');
    header('Cache-Control: no-store');
    $a = $_GET['a']; $dev = $_GET['d'] ?? '';
    if (!in_array($a, ['allow', 'block', 'list', 'admin', 'unadmin'], true) || !hash_equals(sign("$a|$dev"), $_GET['k'] ?? '')) { http_response_code(403); exit('Enlace no válido'); }
    $msg = '';
    if ($a !== 'list') {
        $msg = with_db($file, function (&$db) use ($a, $dev) {
            if (!isset($db['devices'][$dev])) return 'Ese aparato ya no está en la lista.';
            $n = $db['devices'][$dev]['name'] ?? 'Aparato';
            if ($a === 'admin' || $a === 'unadmin') {
                $db['devices'][$dev]['admin'] = $a === 'admin';
                if ($a === 'admin') $db['devices'][$dev]['status'] = 'allowed';
                return ($a === 'admin' ? '🛠 Ahora es desarrollador: ' : 'Ya no es desarrollador: ') . $n;
            }
            $db['devices'][$dev]['status'] = $a === 'allow' ? 'allowed' : 'blocked';
            $db['devices'][$dev]['changed'] = time();
            return ($a === 'allow' ? '✅ Permitido: ' : '⛔ Bloqueado: ') . $n;
        });
    }
    with_db($file, function (&$db) {
        $n = 0;
        foreach ($db['devices'] as &$d) if (empty($d['geo']) && !empty($d['ip']) && $n++ < 10) $d['geo'] = geo($d['ip']);
    });
    $db = json_decode(@file_get_contents($file) ?: '{}', true) ?: ['devices' => []];
    $labels = ['allowed' => '✅ Permitido', 'blocked' => '⛔ Bloqueado', 'pending' => '⏳ Esperando'];
    echo '<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><title>Noir+ · Aparatos</title>'
        . '<body style="background:#0b0b0c;color:#eee;font:15px sans-serif;max-width:680px;margin:auto;padding:20px">'
        . '<h2 style="font-weight:600">Noir+ · Aparatos</h2>' . ($msg ? '<p style="font-size:17px">' . h($msg) . '</p>' : '');
    $devs = $db['devices'] ?? [];
    uasort($devs, fn($x, $y) => ($y['seen'] ?? 0) <=> ($x['seen'] ?? 0));
    foreach ($devs as $id => $d) {
        echo '<div style="background:#1c1c1f;border-radius:14px;padding:14px 16px;margin:10px 0">'
            . device_card($id, $d) . '<p>' . ($labels[$d['status'] ?? 'pending'] ?? '') . (!empty($d['admin']) ? ' · 🛠 Desarrollador' : '') . ' · última vez ' . date('d/m/Y H:i', (int)($d['seen'] ?? 0)) . '</p>'
            . (($d['status'] ?? '') !== 'allowed' ? button(link_for('allow', $id), 'Permitir', '#2e7d32') : '')
            . (($d['status'] ?? '') !== 'blocked' ? button(link_for('block', $id), 'Bloquear', '#b3261e') : '')
            . (empty($d['admin']) ? button(link_for('admin', $id), 'Hacer desarrollador', '#3a3a40') : button(link_for('unadmin', $id), 'Quitar desarrollador', '#3a3a40'))
            . '</div>';
    }
    exit('</body>');
}

// ───────────── La app ─────────────
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');
if (($_SERVER['HTTP_X_NOIR_APP'] ?? '') !== APP_KEY) { http_response_code(403); exit('{"error":"app"}'); }
$dev = $_SERVER['HTTP_X_NOIR_DEVICE'] ?? '';
if (!preg_match('/^[a-zA-Z0-9-]{8,64}$/', $dev)) { http_response_code(400); exit('{"error":"device"}'); }
$name   = mb_substr(trim(rawurldecode($_SERVER['HTTP_X_NOIR_DEVICE_NAME'] ?? '')), 0, 60) ?: 'Aparato';
$kind   = mb_substr($_SERVER['HTTP_X_NOIR_DEVICE_KIND'] ?? '', 0, 20);
$user   = mb_substr(trim(rawurldecode($_SERVER['HTTP_X_NOIR_USER'] ?? '')), 0, 60);
$ver    = mb_substr($_SERVER['HTTP_X_NOIR_VERSION'] ?? '', 0, 20);
$legacy = ($_SERVER['HTTP_X_NOIR_LEGACY'] ?? '') === '1';
$ip     = $_SERVER['REMOTE_ADDR'] ?? '';

// Desarrollador (aparatos marcados como tal): ver la lista y dar o quitar permiso desde la propia app
if (isset($_GET['api'])) {
    $db = json_decode(@file_get_contents($file) ?: '{}', true) ?: ['devices' => []];
    $me = $db['devices'][$dev] ?? null;
    if (!$me || empty($me['admin']) || ($me['status'] ?? '') !== 'allowed') { http_response_code(403); exit('{"error":"admin"}'); }
    if ($_GET['api'] === 'set') {
        $target = $_GET['d'] ?? ''; $to = $_GET['s'] ?? '';
        if (!in_array($to, ['allowed', 'blocked'], true) || $target === $dev) { http_response_code(400); exit('{"error":"set"}'); }
        with_db($file, function (&$db) use ($target, $to) {
            if (isset($db['devices'][$target])) { $db['devices'][$target]['status'] = $to; $db['devices'][$target]['changed'] = time(); }
        });
        $db = json_decode(@file_get_contents($file) ?: '{}', true) ?: ['devices' => []];
    }
    $list = [];
    foreach ($db['devices'] as $id => $d) {
        $g = $d['geo'] ?? [];
        $list[] = ['id' => $id, 'name' => $d['name'] ?? 'Aparato', 'kind' => $d['kind'] ?? '', 'user' => $d['user'] ?? '',
            'status' => $d['status'] ?? 'pending', 'admin' => !empty($d['admin']), 'me' => $id === $dev,
            'place' => implode(', ', array_filter([$g['city'] ?? '', $g['regionName'] ?? '', $g['country'] ?? ''])),
            'isp' => $g['isp'] ?? '', 'hosting' => !empty($g['hosting']), 'ip' => $d['ip'] ?? '', 'ver' => $d['ver'] ?? '',
            'first' => (int)($d['first'] ?? 0), 'seen' => (int)($d['seen'] ?? 0)];
    }
    usort($list, fn($x, $y) => [($x['status'] === 'pending' ? 0 : 1), -$x['seen']] <=> [($y['status'] === 'pending' ? 0 : 1), -$y['seen']]);
    echo json_encode(['devices' => $list], JSON_UNESCAPED_UNICODE);
    exit;
}

[$status, $isNew] = with_db($file, function (&$db) use ($dev, $name, $kind, $user, $ver, $legacy, $ip) {
    $d = $db['devices'][$dev] ?? null;
    $isNew = $d === null;
    if ($isNew) $d = ['status' => $legacy ? 'allowed' : 'pending', 'first' => time(), 'legacy' => $legacy];
    if (($d['ip'] ?? '') !== $ip || empty($d['geo'])) $d['geo'] = geo($ip);
    $d['name'] = $name; $d['kind'] = $kind; $d['ver'] = $ver; $d['ip'] = $ip; $d['seen'] = time();
    if ($user !== '') $d['user'] = $user;
    $db['devices'][$dev] = $d;
    return [$d['status'], $isNew];
});
$db = json_decode(@file_get_contents($file) ?: '{}', true) ?: ['devices' => []];
$isAdmin = !empty($db['devices'][$dev]['admin']);
$pending = $isAdmin ? count(array_filter($db['devices'], fn($x) => ($x['status'] ?? '') === 'pending')) : 0;

if ($isNew) {
    $d = json_decode(file_get_contents($file), true)['devices'][$dev];
    if ($status === 'pending') {
        mail_admin('Noir+ · Alguien quiere usar la app: ' . $name,
            '<div style="font:15px sans-serif"><h2 style="font-weight:600">Un aparato nuevo pide permiso</h2>' . device_card($dev, $d)
            . button(link_for('allow', $dev), 'Permitir', '#2e7d32') . button(link_for('block', $dev), 'Bloquear', '#b3261e')
            . '<p><a href="' . h(link_for('list')) . '">Ver todos los aparatos</a></p></div>');
    } else {
        mail_admin('Noir+ · Aparato que ya usaba la app: ' . $name,
            '<div style="font:15px sans-serif"><h2 style="font-weight:600">Aprobado automáticamente</h2><p>Ya usaba Noir+ antes de activar los permisos. Si no es tuyo, bloquéalo.</p>'
            . device_card($dev, $d) . button(link_for('block', $dev), 'Bloquear', '#b3261e')
            . '<p><a href="' . h(link_for('list')) . '">Ver todos los aparatos</a></p></div>');
    }
}
echo json_encode(['status' => $status, 'admin' => $isAdmin, 'pending' => $pending]);
