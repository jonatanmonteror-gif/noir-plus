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
    $label = trim((string)($d['label'] ?? ''));
    return '<p style="font:15px sans-serif;line-height:1.5">'
        . ($label !== '' ? '<span style="font-size:18px;font-weight:700">' . h($label) . '</span><br><span style="color:#999">' . h($d['name'] ?? 'Aparato') . '</span> · '
            : '<b>' . h($d['name'] ?? 'Aparato') . '</b> · ') . h($kinds[$d['kind'] ?? ''] ?? ($d['kind'] ?? '')) . '<br>'
        . 'Usuario de la lista: <b>' . h($d['user'] ?? '—') . '</b><br>'
        . geo_text($d)
        . 'IP: ' . h($d['ip'] ?? '') . ' · Versión: ' . h($d['ver'] ?? '') . '<br>'
        . 'Primera vez: ' . date('d/m/Y H:i', (int)($d['first'] ?? time())) . '</p>';
}

/** Cuenta del proveedor de un aparato: la que tiene, la enviada esperando confirmación y el formulario para asignar otra. */
function account_box(string $id, array $d): string {
    $o = $d['offer'] ?? null;
    $state = '';
    if ($o) $state = '<p style="color:#e0a43a">⏳ Cuenta enviada (' . h($o['user']) . ' · ' . h(parse_url($o['server'], PHP_URL_HOST)) . '), esperando que la actives en el aparato · '
        . '<a style="color:#aaa" href="' . h(link_for('unassign', $id)) . '">retirar</a></p>';
    elseif (($d['offerResult'] ?? '') === 'ok') $state = '<p style="color:#7bc67e">✅ Cuenta activada en el aparato el ' . date('d/m/Y H:i', (int)($d['offerAt'] ?? 0)) . '</p>';
    elseif (($d['offerResult'] ?? '') === 'no') $state = '<p style="color:#e57373">✗ Rechazó la cuenta enviada el ' . date('d/m/Y H:i', (int)($d['offerAt'] ?? 0)) . '</p>';
    return '<details style="margin-top:10px"' . ($o ? ' open' : '') . '><summary style="cursor:pointer;color:#ccc;font-weight:600">🔑 Cuenta del proveedor</summary>' . $state
        . '<form method="post" action="' . h(link_for('assign', $id)) . '" style="margin-top:8px">'
        . '<textarea name="link" rows="3" required placeholder="Pega aquí el enlace del proveedor (M3U con username= y password=)" '
        . 'style="width:100%;box-sizing:border-box;background:#0f0f11;color:#eee;border:1px solid #333;border-radius:10px;padding:10px;font:14px monospace"></textarea>'
        . '<button style="margin-top:8px;padding:11px 20px;border:0;border-radius:24px;background:#e0a43a;color:#000;font:600 15px sans-serif;cursor:pointer">Asignar a este aparato</button>'
        . '<p style="color:#888;font-size:13px">Se sacan solos el servidor, el usuario y la contraseña. El aparato pedirá confirmación antes de activarla.</p></form></details>';
}

/** Nombre para saber de quién o de qué es el aparato (solo lo ves tú). */
function label_box(string $id, array $d): string {
    $l = (string)($d['label'] ?? '');
    return '<details style="margin-top:10px"><summary style="cursor:pointer;color:#ccc;font-weight:600">🏷 ' . ($l !== '' ? 'Cambiar el nombre' : 'Ponerle un nombre') . '</summary>'
        . '<form method="post" action="' . h(link_for('label', $id)) . '" style="margin-top:8px;display:flex;gap:8px;flex-wrap:wrap">'
        . '<input name="label" maxlength="50" value="' . h($l) . '" placeholder="Ej.: Tele del salón de mamá" '
        . 'style="flex:1;min-width:200px;background:#0f0f11;color:#eee;border:1px solid #333;border-radius:10px;padding:10px;font:15px sans-serif">'
        . '<button style="padding:10px 18px;border:0;border-radius:24px;background:#3a3a40;color:#fff;font:600 15px sans-serif;cursor:pointer">Guardar</button></form>'
        . '<p style="color:#888;font-size:13px;margin:6px 0 0">Déjalo vacío para quitarlo.</p></details>';
}

function button(string $url, string $label, string $bg): string {
    return '<a href="' . h($url) . '" style="display:inline-block;padding:12px 22px;margin:4px 8px 4px 0;border-radius:24px;background:'
        . $bg . ';color:#fff;font:600 15px sans-serif;text-decoration:none">' . h($label) . '</a>';
}

/**
 * Saca servidor, usuario y contraseña de lo que pegues: el enlace M3U (get.php?username=…&password=…),
 * un enlace de canal (/live/usuario/contraseña/123.ts), o texto con «usuario:» y «contraseña:».
 */
function parse_provider(string $t): ?array {
    $t = trim($t);
    if ($t === '') return null;
    if (preg_match('~https?://[^\s"\'<>]+~i', $t, $m)) {
        $u = parse_url($m[0]);
        if (!$u || empty($u['host'])) return null;
        $origin = strtolower($u['scheme']) . '://' . $u['host'] . (isset($u['port']) ? ':' . $u['port'] : '');
        parse_str($u['query'] ?? '', $q);
        if (!empty($q['username']) && !empty($q['password'])) return [$origin, (string)$q['username'], (string)$q['password']];
        $parts = array_values(array_filter(explode('/', $u['path'] ?? ''), 'strlen'));
        if (count($parts) >= 3 && in_array(strtolower($parts[0]), ['live', 'movie', 'series', 'timeshift'], true))
            return [$origin, rawurldecode($parts[1]), rawurldecode($parts[2])];
        if (count($parts) >= 3 && preg_match('/^\d+(\.\w+)?$/', $parts[2])) return [$origin, rawurldecode($parts[0]), rawurldecode($parts[1])];
        if (preg_match('~(?:usuario|user(?:name)?)\s*[:=]\s*(\S+)~iu', $t, $a) && preg_match('~(?:contrase(?:ñ|n)a|pass(?:word)?|clave)\s*[:=]\s*(\S+)~iu', $t, $b))
            return [$origin, $a[1], $b[1]];
        $rest = preg_split('/\s+/', trim(str_replace($m[0], '', $t)));
        if (count($rest) >= 2 && $rest[0] !== '') return [$origin, $rest[0], $rest[1]];
        return null;
    }
    $tok = preg_split('/\s+/', $t);
    if (count($tok) >= 3 && preg_match('~^[\w.-]+(:\d+)?$~', $tok[0])) return ['http://' . $tok[0], $tok[1], $tok[2]];
    return null;
}

/** Pregunta al proveedor si la cuenta funciona (caducidad y conexiones). Solo orientativo: si no contesta, se asigna igual. */
function check_account(string $server, string $user, string $pass): array {
    $url = rtrim($server, '/') . '/player_api.php?username=' . rawurlencode($user) . '&password=' . rawurlencode($pass);
    $ctx = stream_context_create(['http' => ['timeout' => 7, 'header' => "User-Agent: NoirPlus\r\n", 'ignore_errors' => true],
        'ssl' => ['verify_peer' => false, 'verify_peer_name' => false]]);
    $j = @file_get_contents($url, false, $ctx);
    $o = $j ? json_decode($j, true) : null;
    $ui = is_array($o) ? ($o['user_info'] ?? null) : null;
    if (!is_array($ui)) return ['ok' => null, 'text' => 'No se ha podido comprobar con el proveedor (se asigna igual).'];
    if ((string)($ui['auth'] ?? '0') !== '1') return ['ok' => false, 'text' => 'El proveedor dice que esta cuenta NO es válida.'];
    $exp = !empty($ui['exp_date']) ? 'caduca el ' . date('d/m/Y', (int)$ui['exp_date']) : 'sin fecha de caducidad';
    $con = isset($ui['max_connections']) ? ' · ' . (int)$ui['max_connections'] . ' conexión(es) a la vez' : '';
    return ['ok' => true, 'text' => 'Cuenta válida · ' . h($ui['status'] ?? 'Active') . ' · ' . $exp . $con];
}

/** Lista de servidores: una dirección por línea (con o sin http://, con o sin el resto del enlace). */
function parse_servers(string $t): array {
    $out = [];
    foreach (preg_split('/[\s,;]+/', trim($t)) as $tok) {
        if ($tok === '') continue;
        if (!preg_match('~^https?://~i', $tok)) {
            if (!preg_match('~^[\w.-]+\.[a-z]{2,}(:\d+)?(/.*)?$~i', $tok) && !preg_match('~^\d+\.\d+\.\d+\.\d+(:\d+)?(/.*)?$~', $tok)) continue;
            $tok = 'http://' . $tok;
        }
        $u = parse_url($tok);
        if (!$u || empty($u['host'])) continue;
        $o = strtolower($u['scheme']) . '://' . strtolower($u['host']) . (isset($u['port']) ? ':' . $u['port'] : '');
        if (!in_array($o, $out, true)) $out[] = $o;
    }
    return array_slice($out, 0, 20);
}

/** Servidores del proveedor: todos los aparatos los reciben y, si el suyo deja de ir, prueban los demás solos. */
function servers_box(array $db): string {
    $s = $db['servers'] ?? [];
    $list = $s ? '<ol style="margin:6px 0 10px;padding-left:22px;color:#ddd">' . implode('', array_map(fn($x) => '<li>' . h($x) . '</li>', $s)) . '</ol>'
        : '<p style="color:#888">Todavía no hay ninguno. Pega aquí las direcciones que te da el proveedor.</p>';
    return '<details style="background:#1c1c1f;border-radius:14px;padding:14px 16px;margin:10px 0"' . ($s ? '' : ' open') . '>'
        . '<summary style="cursor:pointer;font-weight:700;font-size:16px">🌐 Servidores del proveedor (' . count($s) . ')</summary>'
        . '<p style="color:#aaa;font-size:13px">Si el servidor de un aparato deja de dar la lista, la app prueba estos por orden y se queda con el primero que funcione (la próxima vez sigue en ese).</p>'
        . $list
        . '<form method="post" action="' . h(link_for('servers')) . '">'
        . '<textarea name="servers" rows="5" placeholder="Una dirección por línea, p. ej.&#10;http://servidor1.com:8080&#10;servidor2.net:80" '
        . 'style="width:100%;box-sizing:border-box;background:#0f0f11;color:#eee;border:1px solid #333;border-radius:10px;padding:10px;font:14px monospace">'
        . h(implode("\n", $s)) . '</textarea>'
        . '<button style="margin-top:8px;padding:10px 18px;border:0;border-radius:24px;background:#e0a43a;color:#000;font:600 15px sans-serif;cursor:pointer">Guardar servidores</button></form></details>';
}

function mask(string $s): string { $n = mb_strlen($s); return $n <= 2 ? str_repeat('•', $n) : mb_substr($s, 0, 1) . str_repeat('•', max(2, $n - 2)) . mb_substr($s, -1); }

// ───────────── Panel: pedir el enlace por email ─────────────
if (($_GET['a'] ?? '') === 'panel' && !isset($_GET['k'])) {
    header('Content-Type: text/html; charset=utf-8');
    header('Cache-Control: no-store');
    $sent = with_db($file, function (&$db) {
        if (time() - (int)($db['panelMail'] ?? 0) < 120) return false;
        $db['panelMail'] = time();
        return true;
    });
    if ($sent) mail_admin('Noir+ · Tu panel de aparatos', '<div style="font:15px sans-serif"><h2 style="font-weight:600">Panel de Noir+</h2>'
        . '<p>Desde aquí ves los aparatos, das o quitas permiso y asignas la cuenta del proveedor.</p>'
        . button(link_for('list'), 'Abrir el panel', '#2e7d32') . '<p style="color:#888">Guárdalo en favoritos. No lo compartas: quien tenga este enlace puede gestionar tus aparatos.</p></div>');
    exit('<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><body style="background:#0b0b0c;color:#eee;font:16px sans-serif;max-width:560px;margin:auto;padding:40px 20px">'
        . '<h2 style="font-weight:600">Noir+ · Panel</h2><p>' . ($sent ? 'Te he enviado el enlace del panel a tu correo de administrador.' : 'Ya te lo envié hace un momento: mira tu correo (y la carpeta de spam).') . '</p></body>');
}

// ───────────── Enlaces del email (tú) ─────────────
if (isset($_GET['a'])) {
    header('Content-Type: text/html; charset=utf-8');
    header('Cache-Control: no-store');
    $a = $_GET['a']; $dev = $_GET['d'] ?? '';
    if (!in_array($a, ['allow', 'block', 'list', 'admin', 'unadmin', 'assign', 'unassign', 'label', 'servers'], true) || !hash_equals(sign("$a|$dev"), $_GET['k'] ?? '')) { http_response_code(403); exit('Enlace no válido'); }
    $msg = '';
    if ($a === 'servers') {
        $srv = parse_servers((string)($_POST['servers'] ?? ''));
        with_db($file, function (&$db) use ($srv) { $db['servers'] = $srv; });
        $msg = $srv ? '🌐 Guardados ' . count($srv) . ' servidor(es). Los aparatos los recibirán al abrir la app.' : 'Lista de servidores vaciada.';
    } elseif ($a !== 'list') {
        // Asignar cuenta: se saca servidor, usuario y contraseña del enlace pegado y se comprueba con el proveedor
        $acc = null; $chk = null;
        if ($a === 'assign') {
            $acc = parse_provider((string)($_POST['link'] ?? ''));
            if ($acc) $chk = check_account($acc[0], $acc[1], $acc[2]);
        }
        $msg = with_db($file, function (&$db) use ($a, $dev, $acc, $chk) {
            if (!isset($db['devices'][$dev])) return 'Ese aparato ya no está en la lista.';
            $n = h($db['devices'][$dev]['name'] ?? 'Aparato');
            if ($a === 'assign') {
                if (!$acc) return '⚠️ No he sabido sacar el servidor, el usuario y la contraseña de lo que has pegado. Pega el enlace M3U que te da el proveedor (el que lleva username= y password=).';
                $db['devices'][$dev]['offer'] = ['id' => bin2hex(random_bytes(6)), 'server' => $acc[0], 'user' => $acc[1], 'pass' => $acc[2], 'at' => time()];
                $db['servers'] = $db['servers'] ?? [];
                if (!in_array(strtolower($acc[0]), $db['servers'], true)) $db['servers'][] = strtolower($acc[0]);
                unset($db['devices'][$dev]['offerResult']);
                if (($db['devices'][$dev]['status'] ?? '') !== 'blocked') $db['devices'][$dev]['status'] = 'allowed';
                return '📨 Cuenta enviada a «' . $n . '».<br><small>Servidor: <b>' . h($acc[0]) . '</b> · Usuario: <b>' . h($acc[1]) . '</b> · Contraseña: <b>' . h(mask($acc[2])) . '</b><br>'
                    . ($chk['ok'] === false ? '⚠️ ' : ($chk['ok'] ? '✅ ' : '')) . $chk['text'] . '<br>El aparato te pedirá confirmar para activarla (en cuanto se abra o en unos segundos si ya está abierto).</small>';
            }
            if ($a === 'label') {
                $l = mb_substr(trim(strip_tags((string)($_POST['label'] ?? ''))), 0, 50);
                if ($l === '') unset($db['devices'][$dev]['label']); else $db['devices'][$dev]['label'] = $l;
                return $l === '' ? 'Nombre quitado de «' . $n . '».' : '🏷 «' . $n . '» ahora se llama <b>' . h($l) . '</b>.';
            }
            if ($a === 'unassign') {
                unset($db['devices'][$dev]['offer']);
                return 'Cuenta retirada de «' . $n . '» (si ya la había activado, sigue con ella).';
            }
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
    echo '<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><title>Noir+ · Panel</title>'
        . '<body style="background:#0b0b0c;color:#eee;font:15px sans-serif;max-width:680px;margin:auto;padding:20px">'
        . '<h2 style="font-weight:600">Noir+ · Panel de aparatos</h2>' . ($msg ? '<div style="font-size:17px;background:#1c1c1f;border-left:3px solid #e0a43a;border-radius:8px;padding:12px 14px;margin:12px 0">' . $msg . '</div>' : '');
    echo servers_box($db);
    $devs = $db['devices'] ?? [];
    uasort($devs, fn($x, $y) => ($y['seen'] ?? 0) <=> ($x['seen'] ?? 0));
    foreach ($devs as $id => $d) {
        echo '<div style="background:#1c1c1f;border-radius:14px;padding:14px 16px;margin:10px 0">'
            . device_card($id, $d) . '<p>' . ($labels[$d['status'] ?? 'pending'] ?? '') . (!empty($d['admin']) ? ' · 🛠 Desarrollador' : '') . ' · última vez ' . date('d/m/Y H:i', (int)($d['seen'] ?? 0)) . '</p>'
            . (($d['status'] ?? '') !== 'allowed' ? button(link_for('allow', $id), 'Permitir', '#2e7d32') : '')
            . (($d['status'] ?? '') !== 'blocked' ? button(link_for('block', $id), 'Bloquear', '#b3261e') : '')
            . (empty($d['admin']) ? button(link_for('admin', $id), 'Hacer desarrollador', '#3a3a40') : button(link_for('unadmin', $id), 'Quitar desarrollador', '#3a3a40'))
            . label_box($id, $d)
            . account_box($id, $d)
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

// Respuesta del aparato a la cuenta enviada desde el panel: ?offer=ok|no&id=…
if (isset($_GET['offer'])) {
    $ok = $_GET['offer'] === 'ok';
    $oid = (string)($_GET['id'] ?? '');
    $res = with_db($file, function (&$db) use ($dev, $ok, $oid) {
        $o = $db['devices'][$dev]['offer'] ?? null;
        if (!$o || !hash_equals((string)$o['id'], $oid)) return null;
        unset($db['devices'][$dev]['offer']);
        $db['devices'][$dev]['offerResult'] = $ok ? 'ok' : 'no';
        $db['devices'][$dev]['offerAt'] = time();
        if ($ok) $db['devices'][$dev]['user'] = $o['user'];
        return [trim((string)($db['devices'][$dev]['label'] ?? '')) ?: ($db['devices'][$dev]['name'] ?? 'Aparato'), $o['user']];
    });
    if ($res) mail_admin('Noir+ · ' . ($ok ? 'Cuenta activada' : 'Cuenta rechazada') . ': ' . $res[0],
        '<div style="font:15px sans-serif"><p>' . ($ok ? '✅ «' . h($res[0]) . '» ha activado la cuenta <b>' . h($res[1]) . '</b>.' : '✗ «' . h($res[0]) . '» ha rechazado la cuenta <b>' . h($res[1]) . '</b>.')
        . '</p><p><a href="' . h(link_for('list')) . '">Abrir el panel</a></p></div>');
    exit(json_encode(['ok' => (bool)$res]));
}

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
        $lbl = trim((string)($d['label'] ?? ''));
        $list[] = ['id' => $id, 'name' => $lbl !== '' ? $lbl . ' (' . ($d['name'] ?? 'Aparato') . ')' : ($d['name'] ?? 'Aparato'), 'kind' => $d['kind'] ?? '', 'user' => $d['user'] ?? '',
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
$offer = $status === 'allowed' ? ($db['devices'][$dev]['offer'] ?? null) : null;
echo json_encode(['status' => $status, 'admin' => $isAdmin, 'pending' => $pending]
    + ($status === 'allowed' && !empty($db['servers']) ? ['servers' => array_values($db['servers'])] : [])
    + ($offer ? ['offer' => ['id' => $offer['id'], 'server' => $offer['server'], 'user' => $offer['user'], 'pass' => $offer['pass']]] : []),
    JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
