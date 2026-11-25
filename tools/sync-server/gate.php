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
date_default_timezone_set('Europe/Madrid');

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
    $j = @file_get_contents('http://ip-api.com/json/' . rawurlencode($ip) . '?fields=status,country,countryCode,regionName,city,isp,org,hosting,mobile&lang=es', false, $ctx);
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

/** Apunta un suceso en el registro de actividad del panel (los últimos 80). */
function log_event(array &$db, string $icon, string $text): void {
    $db['log'][] = [time(), $icon, $text];
    $db['log'] = array_slice($db['log'], -80);
}

/**
 * Comprueba un servidor del proveedor. Con la cuenta de prueba ([$acct] = [usuario, contraseña]) la prueba es real:
 * entra con ella como lo haría la app. Sin cuenta solo se puede saber si el servidor contesta.
 * Devuelve [funciona, milisegundos, motivo].
 */
function probe_server(string $server, ?array $acct = null): array {
    $t0 = microtime(true);
    $ctx = stream_context_create(['http' => ['timeout' => 6, 'header' => "User-Agent: NoirPlus-Check\r\n", 'ignore_errors' => true],
        'ssl' => ['verify_peer' => false, 'verify_peer_name' => false]]);
    $url = rtrim($server, '/') . '/player_api.php' . ($acct ? '?username=' . rawurlencode($acct[0]) . '&password=' . rawurlencode($acct[1]) : '');
    $body = @file_get_contents($url, false, $ctx);
    $ms = (int)round((microtime(true) - $t0) * 1000);
    $code = 0;
    foreach ($http_response_header ?? [] as $hl) if (preg_match('~^HTTP/\S+\s+(\d{3})~', $hl, $m)) $code = (int)$m[1];
    if ($body === false || $code === 0) return [false, $ms, $ms >= 5900 ? 'No contesta (tiempo agotado)' : 'No se puede conectar'];
    if ($code === 400 && stripos((string)$body, 'HTTPS port') !== false) return [false, $ms, 'Ese puerto es https: pon https:// delante en la lista'];
    if ($code >= 500) return [false, $ms, 'El servidor da error (' . $code . ')'];
    $j = json_decode((string)$body, true);
    $ui = is_array($j) ? ($j['user_info'] ?? null) : null;
    if ($acct) {
        if (is_array($ui) && (string)($ui['auth'] ?? '0') === '1') return [true, $ms, 'Tu cuenta de prueba entra'];
        if (is_array($ui)) return [true, $ms, 'Funciona, pero la cuenta de prueba no entra (¿caducada?)'];
        return [false, $ms, 'No acepta la cuenta (respuesta ' . $code . ')'];
    }
    if (is_array($ui) || isset($j['server_info'])) return [true, $ms, 'Contesta como panel Xtream'];
    if (in_array($code, [401, 403, 404], true)) return [true, $ms, 'Contesta'];
    return [false, $ms, 'Contesta, pero no como panel Xtream (' . $code . ')'];
}

/** Lee la cuenta de un cliente en el proveedor: [caducidad, conexiones contratadas, en uso, estado] o null. */
function client_account(string $server, string $user, string $pass, ?string &$why = null): ?array {
    $ctx = stream_context_create(['http' => ['timeout' => 8, 'header' => "User-Agent: NoirPlus-Check\r\n", 'ignore_errors' => true],
        'ssl' => ['verify_peer' => false, 'verify_peer_name' => false]]);
    $j = @file_get_contents(rtrim($server, '/') . '/player_api.php?username=' . rawurlencode($user) . '&password=' . rawurlencode($pass), false, $ctx);
    $code = 0;
    foreach ($http_response_header ?? [] as $hl) if (preg_match('~^HTTP/\S+\s+(\d{3})~', $hl, $m)) $code = (int)$m[1];
    $o = $j ? json_decode($j, true) : null;
    $ui = is_array($o) ? ($o['user_info'] ?? null) : null;
    if (!is_array($ui)) {
        $why = $j === false || !$code ? 'servidor sin respuesta' : ($code === 400 && stripos((string)$j, 'HTTPS port') !== false ? 'puerto https usado con http'
            : (in_array($code, [401, 403, 404], true) ? 'usuario o contraseña no reconocidos' : 'respuesta ' . $code));
        return null;
    }
    return ['exp' => (int)($ui['exp_date'] ?? 0), 'max' => (int)($ui['max_connections'] ?? 0), 'act' => (int)($ui['active_cons'] ?? 0),
        'st' => (string)((string)($ui['auth'] ?? '0') === '1' ? ($ui['status'] ?? 'Active') : 'Sin acceso'), 'at' => time()];
}

/**
 * Clientes de Smart One: consulta su cuenta en el proveedor (si falla con su servidor, prueba los de tu lista)
 * y avisa 7 días antes de que caduque, el mismo día, y 14 días antes de que caduque su licencia de Smart One.
 */
/** Fecha de renovación de un cliente: la que pusiste a mano o, si no hay, la que da el proveedor (0 = no se sabe o sin caducidad). */
function client_renew(array $c): int { return !empty($c['renew']) ? (int)$c['renew'] : (int)($c['acc']['exp'] ?? 0); }

function check_clients(string $file): void {
    $db = json_decode(@file_get_contents($file) ?: '{}', true) ?: [];
    $res = [];
    foreach ($db['clients'] ?? [] as $cid => $c) {
        if (empty($c['user'])) continue;
        // Su servidor (también con la otra forma http/https) y, si no, los de tu lista
        $try = [$c['server'] ?? '', preg_match('~^https://~', $c['server'] ?? '') ? preg_replace('~^https://~', 'http://', $c['server'] ?? '') : preg_replace('~^http://~', 'https://', $c['server'] ?? '')];
        foreach ($db['servers'] ?? [] as $s) $try[] = $s;
        $a = null; $whys = [];
        foreach (array_unique(array_filter(array_map('strtolower', $try))) as $s) {
            $w = null;
            if ($a = client_account($s, $c['user'], $c['pass'] ?? '', $w)) { $a['srv'] = $s; break; }
            $whys[$w] = true;
        }
        $res[$cid] = $a ?: ['err' => isset($whys['usuario o contraseña no reconocidos']) ? 'El proveedor no la reconoce (baja, caducada o contraseña cambiada)'
            : (isset($whys['servidor sin respuesta']) && count($whys) === 1 ? 'Ningún servidor responde ahora mismo' : 'No responde: ' . implode(', ', array_keys($whys)))];
    }
    with_db($file, function (&$db) use ($res) {
        foreach ($db['clients'] ?? [] as $cid => $_) {
            $c = &$db['clients'][$cid];
            if (isset($res[$cid])) {
                $a = $res[$cid];
                if (empty($a['err'])) {
                    $c['acc'] = $a; unset($c['accErr'], $c['accWhy'], $c['gone']);
                    // Si el proveedor ya da una fecha posterior a la que pusiste a mano, es que se renovó: manda la del proveedor
                    if (!empty($c['renew']) && (int)$a['exp'] > (int)$c['renew']) unset($c['renew']);
                } else {
                    // Se guarda el último dato bueno (su caducidad) y desde cuándo el proveedor ya no la reconoce
                    $c['accErr'] = time(); $c['accWhy'] = $a['err'];
                    if (strpos($a['err'], 'no la reconoce') !== false && empty($c['gone'])) $c['gone'] = time();
                }
            }
            $who = $c['name'] ?: ($c['mac'] ?: 'Cliente');
            $exp = client_renew($c);
            if ($exp > 0) {
                $days = (int)ceil(($exp - time()) / 86400);
                if ($days <= 7 && $days >= 0) alert_admin($db, 'cexp:' . $cid . ':' . ($days === 0 ? 'hoy' : 'semana'), 6 * 86400,
                    '⏳ ' . $who . ': la cuenta caduca ' . ($days === 0 ? 'HOY' : 'en ' . $days . ' días'),
                    '<p>La cuenta de <b>' . h($who) . '</b>' . (!empty($c['user']) ? ' (' . h($c['user']) . ')' : '') . ' caduca el <b>' . date('d/m/Y', $exp) . '</b>.</p>');
            }
            unset($c);
        }
        $db['clientsAt'] = time();
    });
}

/** Comprueba todos los servidores y guarda el resultado; el recomendado es el primero de tu lista que funcione. */
function check_servers(string $file): void {
    $db = json_decode(@file_get_contents($file) ?: '{}', true) ?: [];
    $res = [];
    $acct = !empty($db['probe']['user']) ? [$db['probe']['user'], $db['probe']['pass'] ?? ''] : null;
    foreach (array_slice($db['servers'] ?? [], 0, 12) as $s) $res[$s] = probe_server($s, $acct);
    with_db($file, function (&$db) use ($res) {
        $prevBest = $db['best'] ?? '';
        foreach ($res as $s => [$ok, $ms, $why]) {
            $h = $db['health'][$s] ?? [];
            if (isset($h['ok']) && $h['ok'] !== $ok) {
                log_event($db, $ok ? '🟢' : '🔴', host_of($s) . ($ok ? ' vuelve a funcionar' : ' ha dejado de funcionar: ' . $why));
                alert_admin($db, 'srv:' . $s . ':' . ($ok ? 'up' : 'down'), 3600, ($ok ? '🟢 Vuelve a funcionar ' : '🔴 Se ha caído ') . host_of($s),
                    '<p>' . ($ok ? 'El servidor <b>' . h(host_of($s)) . '</b> vuelve a funcionar.' : 'El servidor <b>' . h(host_of($s)) . '</b> ha dejado de funcionar: ' . h($why) . '.') . '</p>');
            }
            $h['ok'] = $ok; $h['ms'] = $ms; $h['why'] = $why; $h['at'] = time();
            if ($ok) { $h['lastOk'] = time(); $h['fails'] = 0; } else { $h['fails'] = (int)($h['fails'] ?? 0) + 1; }
            $db['health'][$s] = $h;
        }
        $db['healthAt'] = time();
        $best = '';
        // El primero de tu lista que funciona, saltando los que en la última hora van mal en los aparatos (si hay otro)
        $okList = array_values(array_filter($db['servers'] ?? [], fn($s) => !empty($db['health'][$s]['ok'])));
        foreach ($okList as $s) if (q_grade(q_sum($db['quality'][$s] ?? [], 1)) !== 'mala') { $best = $s; break; }
        if ($best === '' && $okList) $best = $okList[0];
        if ($best !== $prevBest) {
            if ($best !== '') log_event($db, '⭐', 'Servidor recomendado: ' . host_of($best) . ($prevBest ? ' (antes ' . host_of($prevBest) . ')' : '') . '. Los aparatos se cambiarán solos.');
            else {
                log_event($db, '⚠️', 'Ningún servidor de la lista funciona ahora mismo');
                alert_admin($db, 'none', 3600, '⚠️ Ningún servidor funciona', '<p>Ahora mismo ninguno de los servidores de tu lista funciona. Los aparatos se quedan en el que tienen.</p>');
            }
        }
        $db['best'] = $best;
    });
}

/** Resumen de calidad de unas muestras [t, reproducciones, arranque ms, cortes, errores]: solo las de las últimas [$hours] horas. */
function q_sum(array $samples, int $hours = 24): array {
    $from = time() - $hours * 3600; $p = 0; $ms = 0; $b = 0; $e = 0;
    foreach ($samples as $s) { if ((int)$s[0] < $from) continue; $p += (int)$s[1]; $ms += (int)$s[2] * max(1, (int)$s[1]); $b += (int)$s[3]; $e += (int)$s[4]; }
    return ['plays' => $p, 'start' => $p ? (int)round($ms / $p) : 0, 'stalls' => $b, 'errors' => $e];
}

/** Texto corto de calidad: «12 reproducciones · arranque 1,8 s · 2 cortes · 0 errores». */
function q_text(array $q): string {
    if (!$q['plays'] && !$q['errors']) return 'Sin datos todavía';
    return $q['plays'] . ' reproducción' . ($q['plays'] === 1 ? '' : 'es') . ' · arranque ' . number_format($q['start'] / 1000, 1, ',', '') . ' s · '
        . $q['stalls'] . ' corte' . ($q['stalls'] === 1 ? '' : 's') . ' · ' . $q['errors'] . ' error' . ($q['errors'] === 1 ? '' : 'es');
}

/** Nota de calidad: buena / regular / mala (para colores y para elegir servidor). */
function q_grade(array $q): string {
    if ($q['plays'] + $q['errors'] < 3) return '';
    $tot = max(1, $q['plays'] + $q['errors']);
    $bad = $q['errors'] / $tot + $q['stalls'] / max(1, $q['plays']) / 3;
    if ($bad > 0.5 || $q['start'] > 12000) return 'mala';
    if ($bad > 0.2 || $q['start'] > 6000) return 'regular';
    return 'buena';
}

/**
 * Aviso al móvil con la app ntfy (gratis): el panel tiene su canal secreto. [$actions] = [[texto, enlace], …]
 * son botones del aviso (p. ej. Permitir / Bloquear) que abren el enlace firmado del panel.
 */
function push_admin(string $title, string $message, array $actions = [], int $priority = 4, array $tags = []): void {
    $topic = ntfy_topic();
    $body = ['topic' => $topic, 'title' => $title, 'message' => $message, 'priority' => $priority, 'tags' => $tags,
        'click' => link_for('list'),
        'actions' => array_map(fn($a) => ['action' => 'view', 'label' => $a[0], 'url' => $a[1], 'clear' => true], array_slice($actions, 0, 3))];
    $ctx = stream_context_create(['http' => ['method' => 'POST', 'timeout' => 5, 'ignore_errors' => true,
        'header' => "Content-Type: application/json\r\n", 'content' => json_encode($body, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES)]]);
    @file_get_contents('https://ntfy.sh/', false, $ctx);
}

/** Canal secreto de ntfy (se crea la primera vez y solo vive en tu servidor). */
function ntfy_topic(): string {
    global $file;
    static $tp = null;
    if ($tp) return $tp;
    $tp = with_db($file, function (&$db) {
        if (empty($db['ntfy'])) $db['ntfy'] = 'noirplus-' . bin2hex(random_bytes(10));
        return $db['ntfy'];
    });
    return $tp;
}

register_shutdown_function(function () {
    foreach ($GLOBALS['pendingPush'] ?? [] as [$s, $m]) push_admin($s, mb_substr($m, 0, 300), [], 4, ['warning']);
});

/** Correo de aviso, como mucho uno por [$key] cada [$every] segundos. */
function alert_admin(array &$db, string $key, int $every, string $subject, string $html): void {
    if (time() - (int)($db['alerts'][$key] ?? 0) < $every) return;
    $db['alerts'][$key] = time();
    $GLOBALS['pendingPush'][] = [$subject, trim(html_entity_decode(strip_tags($html)))];
    mail_admin('Noir+ · ' . $subject, '<div style="font:15px sans-serif">' . $html . '<p><a href="' . h(link_for('list')) . '">Abrir el panel</a></p></div>');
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
        if (count($parts) >= 3 && in_array(strtolower($parts[0]), ['live', 'movie', 'series', 'timeshift', 'playlist'], true))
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

/** Hace cuánto: «hace 3 min», «hace 2 h», «ayer»… */
function ago(int $t): string {
    if ($t <= 0) return '—';
    $s = time() - $t;
    if ($s < 60) return 'ahora';
    if ($s < 3600) return 'hace ' . intdiv($s, 60) . ' min';
    if ($s < 86400) return 'hace ' . intdiv($s, 3600) . ' h';
    if ($s < 172800) return 'ayer';
    if ($s < 30 * 86400) return 'hace ' . intdiv($s, 86400) . ' días';
    return date('d/m/Y', $t);
}

/** «Caduca el 12/03/2027 (en 108 días) · 1/2 pantallas» con colores si está cerca o al límite. */
function acc_text(array $a): string {
    $exp = (int)($a['exp'] ?? 0);
    $days = $exp ? (int)ceil(($exp - time()) / 86400) : null;
    $e = $exp ? 'Caduca el ' . date('d/m/Y', $exp) . ' (' . ($days < 0 ? 'caducada' : ($days === 0 ? 'hoy' : 'en ' . $days . ' días')) . ')' : 'Sin caducidad';
    $eColor = $days !== null && $days <= 7 ? 'var(--bad)' : ($days !== null && $days <= 30 ? 'var(--warn)' : 'var(--tx)');
    $max = (int)($a['max'] ?? 0); $act = (int)($a['act'] ?? 0);
    $c = $max ? ' · <span style="color:' . ($act >= $max ? 'var(--bad)' : 'var(--tx)') . '">viendo ahora ' . $act . ' de ' . $max . ' contratada' . ($max === 1 ? '' : 's') . '</span>' : '';
    return '<span style="color:' . $eColor . '">' . $e . '</span>' . $c;
}

function host_of(string $u): string { $h = parse_url($u, PHP_URL_HOST); $p = parse_url($u, PHP_URL_PORT); return $h ? $h . ($p ? ':' . $p : '') : $u; }

/** Panel de control completo (una sola página, sin nada externo). */
/** Página aparte de clientes de Smart One (otra pestaña), con modo claro y oscuro. */
function render_clients(array $db, string $msg, bool $running = false): void {
    echo '<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex">'
        . '<title>Noir+ · Listas</title><script>try{document.documentElement.dataset.theme=localStorage.getItem("noirTheme")||"dark"}catch(e){}</script><style>
:root{--bg:#08080a;--card:#121215;--card2:#18181c;--line:#26262c;--tx:#f2f2f4;--sub:#9a9aa3;--acc:#e0a43a;--ok:#3ecf8e;--warn:#f5b941;--bad:#ef5b5b;--blue:#5b9cf5}
[data-theme=light]{--bg:#f4f4f6;--card:#ffffff;--card2:#f0f0f3;--line:#e2e2e8;--tx:#16161a;--sub:#6b6b76;--acc:#c98a1d;--ok:#1f9d63;--warn:#c27c00;--bad:#d23a3a;--blue:#2f6fd6}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--tx);font:14px/1.45 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,Inter,sans-serif;transition:background .2s,color .2s}
.wrap{max-width:1180px;margin:auto;padding:22px 18px 60px}header{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-bottom:18px}
.brand{display:flex;align-items:center;gap:12px}.logo{width:38px;height:38px;border-radius:10px;background:linear-gradient(135deg,#e0a43a,#b5651d);display:grid;place-items:center;font-weight:800;color:#000}
h1{font-size:20px;margin:0}.muted{color:var(--sub)}.small{font-size:12px}.mono{font-family:ui-monospace,Menlo,Consolas,monospace;font-size:12.5px}
.panel{background:var(--card);border:1px solid var(--line);border-radius:16px;padding:16px}.panel h2{font-size:14px;margin:0;font-weight:700;text-transform:uppercase;letter-spacing:.6px;color:var(--sub)}
.btn{display:inline-flex;align-items:center;gap:6px;border:1px solid var(--line);background:var(--card2);color:var(--tx);padding:8px 14px;border-radius:999px;font:600 13px inherit;font-family:inherit;cursor:pointer;text-decoration:none;white-space:nowrap}
.btn.pri{background:var(--acc);color:#000;border-color:var(--acc)}[data-theme=light] .btn.pri{background:#16161a;border-color:#16161a;color:#fff}textarea{width:100%;background:var(--card2);color:var(--tx);border:1px solid var(--line);border-radius:10px;padding:10px;font:13px ui-monospace,Menlo,monospace}
.flash{background:var(--card);border:1px solid var(--line);border-left:3px solid var(--acc);border-radius:12px;padding:12px 14px;margin:0 0 16px}
.kpis{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:10px;margin-bottom:16px}.kpi{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:14px 16px}.kpi b{display:block;font-size:24px;margin-top:2px}
table tr.crow:hover td{background:var(--card2)}
.chips{display:flex;gap:6px;flex-wrap:wrap}.chip{display:inline-flex;align-items:center;gap:6px;padding:7px 12px;border-radius:999px;border:1px solid var(--line);background:transparent;color:var(--sub);cursor:pointer;font:600 12px inherit;font-family:inherit}
.chip.on{background:var(--tx);color:var(--bg);border-color:var(--tx)}.chip b{font-weight:700;opacity:.7}.chip i{width:8px;height:8px;border-radius:50%;display:inline-block}
.msel{appearance:none;-webkit-appearance:none;background:transparent url("data:image/svg+xml,%3Csvg xmlns=%27http://www.w3.org/2000/svg%27 width=%2710%27 height=%276%27%3E%3Cpath d=%27M0 0l5 6 5-6z%27 fill=%27%239a9aa3%27/%3E%3C/svg%3E") no-repeat right 2px center;border:0;border-bottom:1px dashed var(--line);color:var(--tx);font-weight:700;font-size:14px;font-family:inherit;padding:0 16px 1px 0;cursor:pointer;max-width:220px}.msel option{background:var(--card);color:var(--tx);font-weight:400}
.app{display:inline-block;padding:2px 9px;border-radius:999px;font-size:11px;font-weight:700;color:var(--c);border:1px solid var(--c)}
</style></head><body><div class="wrap">';
    // Listas: una fila por cuenta del proveedor (el usuario) y, dentro, los aparatos donde está puesta (Smart One, Buffon, Noir+…)
    $apps = ['smartone' => ['Smart One', '#5b9cf5'], 'noirplus' => ['Noir+', '#e0a43a'], 'buffon' => ['Buffon', '#b07cf0'], 'otra' => ['Otra', '#9a9aa3']];
    $users = $db['users'] ?? [];
    $G = [];
    $newer = fn($a, $b) => !$b || (int)($a['at'] ?? 0) > (int)($b['at'] ?? 0);
    foreach ($db['clients'] ?? [] as $cid => $c) {
        $c['app'] = $c['app'] ?? 'smartone'; $c['cid'] = $cid;
        $k = !empty($c['user']) ? 'u:' . strtolower($c['user']) : 'c:' . $cid;
        $g = &$G[$k];
        $g['key'] = $k; $g['user'] = $c['user'] ?? ''; $g['items'][] = $c;
        if (!empty($c['acc']) && $newer($c['acc'], $g['acc'] ?? null)) $g['acc'] = $c['acc'];
        if (!empty($c['renew'])) $g['renew'] = max((int)($g['renew'] ?? 0), (int)$c['renew']);
        if (!empty($c['accErr'])) $g['accWhy'] = (string)($c['accWhy'] ?? '');
        if (!empty($c['gone'])) $g['gone'] = min((int)($g['gone'] ?? PHP_INT_MAX), (int)$c['gone']);
        unset($g);
    }
    foreach ($db['devices'] ?? [] as $d) {
        $u = trim((string)($d['user'] ?? ''));
        if ($u === '' || $u === 'Lista M3U') continue;
        $k = 'u:' . strtolower($u);
        $g = &$G[$k];
        $g['key'] = $k; $g['user'] = $g['user'] ?? $u;
        $own = (!empty($d['owner']) && isset($users[$d['owner']])) ? $users[$d['owner']]['name'] : '';
        $g['items'][] = ['auto' => true, 'app' => 'noirplus', 'name' => $own, 'device' => trim((string)($d['label'] ?? '')) ?: ($d['name'] ?? 'Aparato'), 'soExp' => -1, 'online' => (time() - (int)($d['seen'] ?? 0)) < 600];
        if (!empty($d['account']) && $newer($d['account'], $g['acc'] ?? null)) $g['acc'] = $d['account'];
        unset($g);
    }
    foreach ($G as $k => &$g) {
        $g['ren'] = client_renew(['renew' => $g['renew'] ?? 0, 'acc' => $g['acc'] ?? null]);
        // Si la lista está en varios aparatos, el usuario es el más antiguo
        $old = $g['items']; usort($old, fn($x, $y) => (int)($x['added'] ?? PHP_INT_MAX) <=> (int)($y['added'] ?? PHP_INT_MAX));
        $names = array_values(array_filter(array_map(fn($i) => trim((string)($i['name'] ?? '')), $old)));
        $g['names'] = array_values(array_unique($names));
        $pick = trim((string)($db['lists'][$k]['name'] ?? ''));
        $g['name'] = in_array($pick, $g['names'], true) ? $pick : ($names[0] ?? ($g['user'] ?: 'Sin nombre'));
        $prices = array_filter(array_map(fn($i) => $i['price'] ?? '', $g['items']), fn($p) => $p !== '');
        $g['price'] = $prices ? max(array_map('floatval', $prices)) : null;
        $g['apps'] = array_values(array_unique(array_map(fn($i) => $i['app'], $g['items'])));
    }
    unset($g);
    usort($G, fn($x, $y) => ($x['ren'] ?: PHP_INT_MAX) <=> ($y['ren'] ?: PHP_INT_MAX));
    $daysTo = fn($ts) => (int)ceil(($ts - time()) / 86400);
    $col = fn($days) => $days <= 7 ? 'var(--bad)' : ($days <= 30 ? 'var(--warn)' : 'var(--ok)');
    $exps = array_filter(array_column($G, 'ren'));
    $nDev = array_sum(array_map(fn($g) => count($g['items']), $G));
    $cnt = fn($k) => count(array_filter($G, fn($g) => in_array($k, $g['apps'], true)));
    $badge = fn($k) => '<span class="app" style="--c:' . ($apps[$k] ?? $apps['otra'])[1] . '">' . ($apps[$k] ?? $apps['otra'])[0] . '</span>';
    $soTxt = function ($i) use ($col, $daysTo) { if (!empty($i['auto'])) return '<span class="muted">—</span>'; $so = (int)($i['soExp'] ?? -1);
        return $so === -1 ? '<span class="muted">De por vida</span>' : ($so === 0 ? '<span style="color:var(--bad)">Caducada</span>' : '<span style="color:' . $col($daysTo($so)) . '">' . date('d/m/Y', $so) . '</span>'); };
    $actions = function ($i) {
        if (!empty($i['auto'])) return '<span class="muted small" title="Sale solo de los aparatos con Noir+">auto</span>';
        $so = (int)($i['soExp'] ?? -1);
        return '<a class="muted small" href="#" onclick=\'editC(' . h(json_encode(['cid' => $i['cid'], 'app' => $i['app'], 'name' => $i['name'] ?? '', 'mac' => $i['mac'] ?? '', 'device' => $i['device'] ?? '',
                'so' => $so > 0 ? date('d/m/Y', $so) : ($so === 0 ? 'caducada' : ''), 'renew' => !empty($i['renew']) ? date('d/m/Y', (int)$i['renew']) : '', 'auto' => !empty($i['acc']['exp']) ? date('d/m/Y', (int)$i['acc']['exp']) : '',
                'price' => $i['price'] ?? '', 'notes' => $i['notes'] ?? '', 'srv' => preg_replace('~:\d+$~', '', (string)($i['server'] ?? '')), 'port' => preg_match('~:(\d+)$~', (string)($i['server'] ?? ''), $pm) ? $pm[1] : '',
                'user' => $i['user'] ?? '', 'pass' => $i['pass'] ?? ''], JSON_UNESCAPED_UNICODE)) . ');return false\'>editar</a>'
            . ' · <a class="muted small" href="' . h(link_for('cdel', $i['cid'])) . '" onclick="return confirm(\'¿Quitar este aparato de la lista?\')">quitar</a>';
    };

    echo '<header><div class="brand"><div class="logo">N+</div><div><h1>Listas</h1><div class="muted small">Cada lista del proveedor y en qué aparatos está puesta · ' . date('d/m/Y H:i') . '</div></div></div>'
        . '<div style="display:flex;gap:8px;flex-wrap:wrap"><button class="btn" id="theme">☀️ Modo claro</button><a class="btn" href="' . h(link_for('list')) . '">Panel de Noir+</a></div></header>';
    if ($msg !== '') echo '<div class="flash">' . $msg . '</div>';
    if ($running) echo '<div class="flash" id="chk">🔄 Comprobando las listas con el proveedor… la página se actualiza sola en unos segundos.</div>'
        . '<script>(function(){var t0=' . (int)($db['clientsAt'] ?? 0) . ',n=0;function p(){fetch("' . link_for('cstat') . '",{cache:"no-store"}).then(function(r){return r.json()}).then(function(j){if(j.at>t0&&!j.run){location.replace(location.href)}else if(++n<60)setTimeout(p,3000);else{var e=document.getElementById("chk");if(e)e.textContent="⚠️ La comprobación está tardando. Recarga la página en un rato."}}).catch(function(){if(++n<60)setTimeout(p,3000)})}setTimeout(p,3000)})()</script>';
    else echo '<div class="muted small" style="margin:-8px 0 12px">Comprobado ' . ago((int)($db['clientsAt'] ?? 0)) . '</div>';
    echo '<div class="kpis"><div class="kpi"><span class="muted small">Listas (usuarios)</span><b>' . count($G) . '</b></div>'
        . '<div class="kpi"><span class="muted small">Aparatos</span><b>' . $nDev . '</b></div>'
        . '<div class="kpi"><span class="muted small">Renuevan en 30 días</span><b style="color:var(--warn)">' . count(array_filter($exps, fn($x) => $x - time() < 30 * 86400 && $x > time())) . '</b></div>'
        . '<div class="kpi"><span class="muted small">Caducadas</span><b style="color:var(--bad)">' . count(array_filter($exps, fn($x) => $x <= time())) . '</b></div>'
        . '<div class="kpi"><span class="muted small">Próxima renovación</span><b style="font-size:18px">' . ($exps ? date('d/m/Y', min(array_filter($exps, fn($x) => $x > time()) ?: $exps)) : '—') . '</b></div></div>';

    // Ganancias: de cada lista con precio, el proveedor se lleva su parte y el resto es tu comisión; con eso se paga tu propia lista
    $cost = (float)($db['money']['cost'] ?? 100);
    $mine0 = (float)($db['money']['mine'] ?? 80);           // tu lista con 1 aparato
    $extra = (float)($db['money']['extra'] ?? 60);          // cada aparato de más en tu lista
    $mDev = max(1, (int)($db['money']['dev'] ?? 1));        // aparatos de tu lista
    $mine = $mine0 + ($mDev - 1) * $extra;
    $eur = fn($x) => str_replace('.', ',', (string)round($x, 2)) . ' €';
    $paid = array_filter($G, fn($g) => ($g['price'] ?? 0) > 0);
    $tot = array_sum(array_map(fn($g) => $g['price'], $paid));
    $com = array_sum(array_map(fn($g) => max(0, $g['price'] - $cost), $paid));
    // Cada lista se renueva una vez al año: va al trimestre de su mes de renovación, empezando por el actual
    $q0 = intdiv((int)date('n') - 1, 3);
    $mn = ['ene–mar', 'abr–jun', 'jul–sep', 'oct–dic'];
    $Q = [];
    for ($i = 0; $i < 4; $i++) { $qq = ($q0 + $i) % 4; $Q[$i] = ['lbl' => ($qq + 1) . 'T · ' . $mn[$qq], 'n' => 0, 'tot' => 0, 'com' => 0, 'who' => []]; }
    foreach ($paid as $g) {
        $r = $g['ren'] > time() ? $g['ren'] : time();          // caducadas o sin fecha: tocan ahora
        $qi = (intdiv((int)date('n', $r) - 1, 3) - $q0 + 4) % 4;
        $Q[$qi]['n']++; $Q[$qi]['tot'] += $g['price']; $Q[$qi]['com'] += max(0, $g['price'] - $cost); $Q[$qi]['who'][] = $g['name'];
    }
    $pct = $mine > 0 ? min(100, round($com / $mine * 100)) : 100;
    echo '<div class="panel" style="margin-bottom:16px"><div style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap"><h2>💶 Ganancias del año</h2>'
        . '<details style="position:relative"><summary class="muted small" style="cursor:pointer">⚙️ Ajustar importes</summary><form method="post" action="' . h(link_for('money')) . '" style="position:absolute;right:0;top:24px;z-index:5;background:var(--card);border:1px solid var(--line);border-radius:12px;padding:12px;display:grid;gap:8px;width:250px">'
        . '<label class="small muted">Coste por lista (€)<input name="cost" value="' . h($cost) . '" style="width:100%;padding:8px;border-radius:8px;border:1px solid var(--line);background:var(--card2);color:var(--tx)"></label>'
        . '<label class="small muted">Lo que cuesta tu lista (€)<input name="mine" value="' . h($mine0) . '" style="width:100%;padding:8px;border-radius:8px;border:1px solid var(--line);background:var(--card2);color:var(--tx)"></label>'
        . '<label class="small muted">Cada dispositivo de más (€)<input name="extra" value="' . h($extra) . '" style="width:100%;padding:8px;border-radius:8px;border:1px solid var(--line);background:var(--card2);color:var(--tx)"></label>'
        . '<label class="small muted">Dispositivos en tu lista<input name="dev" type="number" min="1" max="10" value="' . $mDev . '" style="width:100%;padding:8px;border-radius:8px;border:1px solid var(--line);background:var(--card2);color:var(--tx)"></label><button class="btn pri">Guardar</button></form></details></div>'
        . '<div class="kpis" style="margin:12px 0 10px"><div class="kpi"><span class="muted small">Listas que pagan</span><b>' . count($paid) . '</b></div>'
        . '<div class="kpi"><span class="muted small">Te queda</span><b style="color:var(--ok)">' . $eur($com) . '</b></div>'
        . '<div class="kpi"><span class="muted small">Tu lista (' . $eur($mine) . ($mDev > 1 ? ' · ' . $mDev . ' dispositivos' : '') . ')</span><b style="color:' . ($com >= $mine ? 'var(--ok)' : 'var(--warn)') . '">' . ($com >= $mine ? 'Cubierta · sobran ' . $eur($com - $mine) : 'Faltan ' . $eur($mine - $com)) . '</b>'
        . '<div style="height:6px;border-radius:3px;background:var(--line);margin-top:8px;overflow:hidden"><div style="height:100%;width:' . $pct . '%;background:' . ($com >= $mine ? 'var(--ok)' : 'var(--warn)') . '"></div></div></div></div>'
        . '<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(200px,1fr));gap:8px">';
    foreach ($Q as $i => $q)
        echo '<div style="border:1px solid var(--line);border-radius:12px;padding:10px 12px"><div style="display:flex;justify-content:space-between"><b>' . $q['lbl'] . ($i === 0 ? ' <span class="muted small">(ahora)</span>' : '') . '</b><b style="color:var(--ok)">+' . $eur($q['com']) . '</b></div>'
            . '<div class="muted small">' . ($q['n'] ? $q['n'] . ($q['n'] === 1 ? ' renovación' : ' renovaciones') : 'Sin renovaciones') . '</div>'
            . ($q['who'] ? '<div class="small" style="margin-top:4px">' . h(implode(', ', $q['who'])) . '</div>' : '') . '</div>';
    echo '</div><p class="muted small" style="margin:8px 0 0">Las listas sin precio o a 0 € no cuentan. Las caducadas o sin fecha cuentan en el trimestre actual.</p></div>';

    echo '<div class="panel" style="margin-bottom:16px"><div style="display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap">'
        . '<div class="chips"><button class="chip on" data-app="all">Todas <b>' . count($G) . '</b></button>';
    foreach ($apps as $k => [$lbl, $c]) if ($cnt($k)) echo '<button class="chip" data-app="' . $k . '"><i style="background:' . $c . '"></i>' . $lbl . ' <b>' . $cnt($k) . '</b></button>';
    echo '</div><div style="display:flex;gap:8px;flex-wrap:wrap"><input type="search" id="cq" placeholder="Buscar…" style="padding:8px 12px;border-radius:999px;border:1px solid var(--line);background:var(--card2);color:var(--tx);font:13px inherit;font-family:inherit">'
        . '<select id="cst" title="Filtrar por estado" style="padding:8px 12px;border-radius:999px;border:1px solid var(--line);background:var(--card2);color:var(--tx);font-size:13px;font-family:inherit"><option value="all">Todos los estados</option><option value="week">Renuevan en 7 días</option><option value="month">Renuevan en 30 días</option><option value="exp">Caducadas</option><option value="err">No se pudo leer</option><option value="none">Sin comprobar / sin cuenta</option></select>'
        . '<select id="cso" title="Ordenar" style="padding:8px 12px;border-radius:999px;border:1px solid var(--line);background:var(--card2);color:var(--tx);font-size:13px;font-family:inherit"><option value="ren">Orden: próxima renovación</option><option value="name">Orden: nombre (A-Z)</option><option value="price">Orden: precio (mayor)</option><option value="n">Orden: más aparatos</option><option value="act">Orden: conexiones en uso</option></select>'
        . '<button class="btn pri" onclick="newC()">➕ Añadir aparato</button><a class="btn" href="' . h(link_for('ccheck')) . '">🔎 Comprobar ahora</a></div></div>';
    if ($G) {
        echo '<div style="overflow-x:auto;margin-top:12px"><table style="width:100%;border-collapse:collapse;font-size:13px;min-width:820px">'
            . '<tr class="muted" style="text-align:left;font-size:11px;text-transform:uppercase;letter-spacing:.5px"><th style="padding:6px 8px">Usuario</th><th style="padding:6px 8px">App</th><th style="padding:6px 8px">Aparatos</th>'
            . '<th style="padding:6px 8px">Cuenta del proveedor</th><th style="padding:6px 8px">Conexiones</th><th style="padding:6px 8px">Licencia de la app</th><th></th></tr>';
        foreach ($G as $gi => $g) {
            $a = $g['acc'] ?? null; $it = $g['items']; $one = count($it) === 1 ? $it[0] : null;
            $stale = isset($g['accWhy']);
            $why = $stale ? str_replace('El proveedor no reconoce esta cuenta (dada de baja, caducada hace tiempo o contraseña cambiada)', 'El proveedor no la reconoce (baja, caducada o contraseña cambiada)', $g['accWhy']) : '';
            $since = fn($ts) => ($n = (int)floor((time() - $ts) / 86400)) <= 0 ? 'hoy' : ($n === 1 ? 'ayer' : 'hace ' . $n . ' días');
            if ($g['ren'] > 0 && $g['ren'] < time()) {
                $exp = '<b style="color:var(--bad)">Caducada</b> <span class="muted">el ' . date('d/m/Y', $g['ren']) . '</span><div class="small" style="color:var(--bad)">' . $since($g['ren']) . '</div>'
                    . ($stale ? '<div class="muted small">El proveedor ya no la reconoce</div>' : '');
            } elseif ($g['ren'] > 0) {
                $dd = $daysTo($g['ren']);
                $exp = '<b style="color:' . $col($dd) . '">' . date('d/m/Y', $g['ren']) . '</b> <span class="muted">(' . ($dd === 0 ? 'hoy' : $dd . ' días') . ')</span>'
                    . ($stale ? '<div class="small" style="color:var(--warn)">Ahora no se puede comprobar: ' . h($why) . '</div>' : '');
            } elseif ($stale) {
                $exp = '<span style="color:var(--bad)">' . (!empty($g['gone']) ? 'No la reconoce desde ' . $since($g['gone']) : 'No se pudo leer') . '</span><div class="muted small" style="max-width:300px">' . h($why) . (strpos($why, 'no la reconoce') !== false ? '. Si sabes cuándo caducó, ponlo con «editar».' : '') . '</div>';
            } elseif ($a) $exp = 'Sin caducidad';
            else $exp = '<span class="muted">' . ($g['user'] === '' ? 'Sin cuenta' : 'Sin comprobar') . '</span>';
            $phones = array_unique(array_filter(array_map(fn($i) => $i['phone'] ?? '', $it)));
            $notes = array_unique(array_filter(array_map(fn($i) => $i['notes'] ?? '', $it)));
            $search = strtolower($g['name'] . ' ' . $g['user'] . ' ' . implode(' ', array_map(fn($i) => ($i['name'] ?? '') . ' ' . ($i['device'] ?? '') . ' ' . ($i['mac'] ?? '') . ' ' . ($i['phone'] ?? '') . ' ' . ($i['notes'] ?? ''), $it)) . ' ' . implode(' ', array_map(fn($k) => $apps[$k][0] ?? '', $g['apps'])));
            if ($one) $devCell = h($one['device'] ?? '') . (!empty($one['mac']) ? '<div class="muted small mono">' . h($one['mac']) . '</div>' : '') . (!empty($one['online']) ? ' <span style="color:var(--ok)" class="small">● en línea</span>' : '');
            else $devCell = '<a href="#" class="tg" data-g="g' . $gi . '" style="color:var(--blue);text-decoration:none;font-weight:600">▸ ' . count($it) . ' aparatos</a>';
            $stt = $g['ren'] > 0 ? ($g['ren'] < time() ? 'exp' : ($g['ren'] - time() <= 7 * 86400 ? 'week' : ($g['ren'] - time() <= 30 * 86400 ? 'month' : 'ok'))) : ($a ? 'ok' : (isset($g['accWhy']) ? 'err' : 'none'));
            echo '<tr class="crow" data-app="' . h(implode(' ', $g['apps'])) . '" data-g="g' . $gi . '" data-s="' . h($search) . '" data-st="' . $stt . '" data-ren="' . (int)$g['ren'] . '" data-name="' . h(mb_strtolower($g['name'])) . '" data-price="' . (float)($g['price'] ?? 0) . '" data-n="' . count($it) . '" data-act="' . (int)($a['act'] ?? 0) . '" style="border-top:1px solid var(--line)">'
                . '<td style="padding:8px"><b>' . h($g['name']) . '</b>' . ($g['price'] !== null ? ' <span class="muted small">· ' . h(str_replace('.', ',', (string)$g['price'])) . ' €</span>' : '')
                . '<div class="muted small mono">' . h($g['user']) . '</div>'
                . implode('', array_map(fn($p) => '<div class="small"><a style="color:var(--blue)" href="tel:' . h(preg_replace('/[^0-9+]/', '', $p)) . '">📞 ' . h($p) . '</a></div>', $phones))
                . ($notes ? '<div class="muted small" style="max-width:240px">' . h(implode(' · ', $notes)) . '</div>' : '') . '</td>'
                . '<td style="padding:8px;white-space:nowrap">' . implode(' ', array_map($badge, $g['apps'])) . '</td>'
                . '<td style="padding:8px;max-width:240px">' . $devCell . '</td>'
                . '<td style="padding:8px">' . $exp . ($a ? '<div class="muted small">' . ($stale ? 'Último dato bueno ' : h($a['st']) . ' · ') . ago((int)$a['at']) . '</div>' : '') . '</td>'
                . '<td style="padding:8px">' . ($a && $a['max'] && !$stale ? '<span style="color:' . ($a['act'] >= $a['max'] ? 'var(--bad)' : 'var(--tx)') . '">' . (int)$a['act'] . ' / ' . (int)$a['max'] . '</span>' : '—') . '</td>'
                . '<td style="padding:8px">' . ($one ? $soTxt($one) : '<span class="muted small">por aparato</span>') . '</td>'
                . '<td style="padding:8px;text-align:right;white-space:nowrap">' . ($one ? $actions($one)
                    : '<a class="muted small" href="#" onclick=\'editL(' . h(json_encode([$g['key'], $g['names'], $g['name']], JSON_UNESCAPED_UNICODE)) . ');return false\'>editar</a>'
                    . ' · <a class="muted small" href="#" onclick=\'delL(' . h(json_encode([$g['key'], $g['name'], count(array_filter($it, fn($i) => empty($i['auto'])))], JSON_UNESCAPED_UNICODE)) . ');return false\'>quitar</a>') . '</td></tr>';
            if (!$one) foreach ($it as $i)
                echo '<tr class="sub" data-p="g' . $gi . '" style="display:none;background:var(--card2)">'
                    . '<td style="padding:6px 8px 6px 26px"><span class="muted">↳</span> ' . h(($i['name'] ?? '') ?: '—') . (($i['price'] ?? '') !== '' ? ' <span class="muted small">· ' . h(str_replace('.', ',', $i['price'])) . ' €</span>' : '') . '</td>'
                    . '<td style="padding:6px 8px">' . $badge($i['app']) . '</td>'
                    . '<td style="padding:6px 8px">' . h($i['device'] ?? '') . (!empty($i['mac']) ? '<div class="muted small mono">' . h($i['mac']) . '</div>' : '') . (!empty($i['online']) ? ' <span style="color:var(--ok)" class="small">● en línea</span>' : '') . '</td>'
                    . '<td></td><td></td><td style="padding:6px 8px">' . $soTxt($i) . '</td>'
                    . '<td style="padding:6px 8px;text-align:right;white-space:nowrap">' . $actions($i) . '</td></tr>';
        }
        echo '</table></div><p id="cnone" class="muted" style="display:none;margin:12px 0 0;text-align:center">Ninguna lista coincide con los filtros.</p><p class="muted small" style="margin:8px 0 0">Una fila por lista del proveedor; si está puesta en varios aparatos, pulsa «▸ aparatos» para verlos. Se comprueban solas cada 6 horas y te aviso 7 días antes y el mismo día de que caduque la cuenta. Los aparatos con Noir+ («auto») salen solos.</p>';
    } else echo '<p class="muted" style="margin:12px 0 0">Todavía no hay listas. Pulsa «➕ Añadir aparato».</p>';
    echo '</div>';
    echo '<div class="panel" id="lpanel" style="display:none;margin-bottom:16px"><h2 style="margin-bottom:10px">Editar lista</h2>'
        . '<form id="lform" method="post" action="' . h(link_for('lname')) . '" style="display:flex;gap:8px;align-items:flex-end;flex-wrap:wrap"><input type="hidden" name="key">'
        . '<label class="small muted" style="flex:1;min-width:220px">Nombre que sale como usuario<select name="name" style="padding:10px;border-radius:10px;border:1px solid var(--line);background:var(--card2);color:var(--tx);font-size:14px;font-family:inherit;width:100%"></select></label>'
        . '<button type="button" class="btn" onclick="document.getElementById(\'lpanel\').style.display=\'none\'">Cancelar</button><button class="btn pri">Guardar</button></form>'
        . '<p class="muted small" style="margin:8px 0 0">Para cambiar los datos de cada aparato, despliega «▸ aparatos» y pulsa «editar» en el que quieras.</p></div>';
    echo '<form id="ldform" method="post" action="' . h(link_for('ldel')) . '" style="display:none"><input name="key"></form>';

    // Formulario de añadir / editar
    $in = 'style="padding:10px;border-radius:10px;border:1px solid var(--line);background:var(--card2);color:var(--tx);font:14px inherit;font-family:inherit;width:100%"';
    echo '<div class="panel" id="cform" style="display:none;margin-bottom:16px"><h2 id="cftitle" style="margin-bottom:10px">Añadir aparato</h2>'
        . '<form method="post" action="' . h(link_for('cadd')) . '" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(210px,1fr));gap:8px">'
        . '<input type="hidden" name="cid">'
        . '<label class="small muted">App<select name="app" ' . $in . '><option value="smartone">Smart One</option><option value="buffon">Buffon</option><option value="noirplus">Noir+</option><option value="otra">Otra</option></select></label>'
        . '<label class="small muted">Quién lo usa / dónde está<input name="name" required ' . $in . '></label>'
        . '<label class="small muted">Aparato (tele, móvil…)<input name="device" ' . $in . '></label>'
        . '<label class="small muted">MAC (si la app la usa)<input name="mac" placeholder="AA:BB:CC:DD:EE:FF" ' . $in . '></label>'
        . '<label class="small muted">Licencia de la app hasta<input name="so" placeholder="27/01/2027 · vacío = de por vida" ' . $in . '></label>'
        . '<label class="small muted">Fecha de renovación de la cuenta<input name="renew" placeholder="dd/mm/aaaa · vacío = la del proveedor" ' . $in . '><span id="rnauto" class="small"></span></label><input type="hidden" name="renew_ok">'
        . '<label class="small muted">Precio de la renovación (€)<input name="price" ' . $in . '></label>'
        . '<label class="small muted" style="grid-column:1/-1">Notas<input name="notes" ' . $in . '></label>'
        . '<label class="small muted" style="grid-column:1/-1">Pega aquí el enlace M3U de la lista y se rellenan solos la dirección, el puerto, el usuario y la contraseña<textarea name="link" rows="2" oninput="cutM3U(this.value)"></textarea></label>'
        . '<label class="small muted">Dirección del servidor<input name="srv" placeholder="http://servidor.com" ' . $in . '></label>'
        . '<label class="small muted">Puerto<input name="port" inputmode="numeric" placeholder="80" ' . $in . '></label>'
        . '<label class="small muted">Usuario<input name="user" autocomplete="off" ' . $in . '></label>'
        . '<label class="small muted">Contraseña<input name="pass" autocomplete="off" ' . $in . '></label>'
        . '<div style="grid-column:1/-1;display:flex;justify-content:flex-end;gap:8px"><button type="button" class="btn" onclick="document.getElementById(\'cform\').style.display=\'none\'">Cancelar</button><button class="btn pri">Guardar</button></div></form></div>';
    echo '<details class="panel"><summary class="small" style="cursor:pointer;color:var(--sub)">📥 Importar o actualizar desde Smart One</summary>'
        . '<form method="post" action="' . h(link_for('cimport')) . '" style="margin-top:8px"><textarea name="data" rows="4" placeholder="Pega aquí la lista copiada de Smart One"></textarea>'
        . '<div style="margin-top:8px;display:flex;justify-content:space-between;align-items:center;gap:8px"><span class="muted small">Si una tele ya estaba, se actualiza. Las contraseñas solo se guardan en tu servidor.</span><button class="btn pri">Importar</button></div></form></details>';
    echo '<script>
function showF(t){var f=document.getElementById("cform");f.style.display="block";document.getElementById("cftitle").textContent=t;f.scrollIntoView({behavior:"smooth"})}
var RN0="";
function newC(){var F=document.querySelector("#cform form");F.reset();F.elements.cid.value="";RN0="";document.getElementById("rnauto").textContent="";showF("Añadir aparato");F.elements.name.focus()}
function cutM3U(v){var F=document.querySelector("#cform form"),m=(v||"").match(/https?:\/\/[^\s"\'<>]+/i);if(!m)return;try{var u=new URL(m[0]),q=u.searchParams,us=q.get("username"),pw=q.get("password");if(!us){var p=u.pathname.split("/").filter(Boolean);if(p.length>=3&&/^(live|movie|series|timeshift|playlist)$/i.test(p[0])){us=p[1];pw=p[2]}else if(p.length>=3){us=p[0];pw=p[1]}}
F.elements.srv.value=u.protocol+"//"+u.hostname;F.elements.port.value=u.port||(u.protocol==="https:"?"443":"80");if(us){F.elements.user.value=decodeURIComponent(us);F.elements.pass.value=decodeURIComponent(pw||"")}}catch(e){}}
function editC(c){var F=document.querySelector("#cform form");F.reset();for(var k in c){if(F.elements[k])F.elements[k].value=c[k]||""}RN0=c.renew||"";document.getElementById("rnauto").textContent=c.auto?"El proveedor dice: "+c.auto:"";showF("Editar aparato")}
document.querySelector("#cform form").addEventListener("submit",function(e){var F=this,v=F.elements.renew.value.trim();F.elements.renew_ok.value="";if(v===RN0)return;
var who=F.elements.name.value||"este aparato",txt=v===""?"quitar la fecha puesta a mano (se usará la del proveedor)":"poner la renovación el "+v+(RN0?" (antes "+RN0+")":"");
if(!confirm("¿Seguro que quieres "+txt+" para "+who+"?")||!confirm("Segunda confirmación: vas a cambiar la fecha de renovación de "+who+". ¿Confirmas?")){e.preventDefault();return}F.elements.renew_ok.value="1"});
function editL(x){var F=document.getElementById("lform"),S=F.elements.name;F.elements.key.value=x[0];S.innerHTML="";x[1].forEach(function(n){var o=document.createElement("option");o.textContent=n;o.value=n;if(n===x[2])o.selected=true;S.appendChild(o)});var P=document.getElementById("lpanel");P.style.display="block";P.scrollIntoView({behavior:"smooth"})}
function delL(x){if(!confirm("¿Quitar la lista de «"+x[1]+"» y sus "+x[2]+" aparatos guardados? Los de Noir+ seguirán saliendo solos mientras usen la lista."))return;var F=document.getElementById("ldform");F.elements.key.value=x[0];F.submit()}
var OPEN={};document.querySelectorAll(".tg").forEach(function(a){a.onclick=function(){var g=a.dataset.g;OPEN[g]=!OPEN[g];a.textContent=a.textContent.replace(/^[▸▾]/,OPEN[g]?"▾":"▸");document.querySelectorAll(\'.sub[data-p="\'+g+\'"]\').forEach(function(r){r.style.display=OPEN[g]?"":"none"});return false}});
(function(){var L={};try{L=JSON.parse(localStorage.getItem("noirLists")||"{}")}catch(e){}var app=L.app||"all",st=L.st||"all",so=L.so||"ren",q="";var rows=[].slice.call(document.querySelectorAll(".crow"));var tb=rows.length?rows[0].parentNode:null;
function subs(g){return [].slice.call(document.querySelectorAll(\'.sub[data-p="\'+g+\'"]\'))}
function ord(){if(!tb)return;var k=so,r=rows.slice().sort(function(a,b){var A=a.dataset,B=b.dataset;if(k==="name")return A.name.localeCompare(B.name,"es");if(k==="ren"){var x=+A.ren||9e12,y=+B.ren||9e12;return x-y}return (+B[k])-(+A[k])||A.name.localeCompare(B.name,"es")});r.forEach(function(x){tb.appendChild(x);subs(x.dataset.g).forEach(function(s){tb.appendChild(s)})})}
function ap(){var n=0;rows.forEach(function(r){var d=r.dataset,okSt=st==="all"||d.st===st||(st==="month"&&(d.st==="week"));var v=(app==="all"||(" "+d.app+" ").indexOf(" "+app+" ")>=0)&&okSt&&(!q||d.s.indexOf(q)>=0);if(v)n++;r.style.display=v?"":"none";subs(d.g).forEach(function(s){s.style.display=v&&OPEN[d.g]?"":"none"})});document.querySelectorAll(".chip").forEach(function(c){c.classList.toggle("on",c.dataset.app===app)});var e=document.getElementById("cnone");if(e)e.style.display=n?"none":"";try{localStorage.setItem("noirLists",JSON.stringify({app:app,st:st,so:so}))}catch(x){}}
document.querySelectorAll(".chip").forEach(function(c){c.onclick=function(){app=c.dataset.app;ap()}});var s=document.getElementById("cq");if(s)s.oninput=function(){q=s.value.toLowerCase().trim();ap()};
var cs=document.getElementById("cst"),co=document.getElementById("cso");if(cs){cs.value=st;cs.onchange=function(){st=cs.value;ap()}}if(co){co.value=so;co.onchange=function(){so=co.value;ord();ap()}}
if(!document.querySelector(\'.chip[data-app="\'+app+\'"]\'))app="all";ord();ap()})();
</script>';
    echo '<script>(function(){var b=document.getElementById("theme");function upd(){var l=document.documentElement.dataset.theme==="light";b.textContent=l?"🌙 Modo oscuro":"☀️ Modo claro"}upd();
b.onclick=function(){var n=document.documentElement.dataset.theme==="light"?"dark":"light";document.documentElement.dataset.theme=n;try{localStorage.setItem("noirTheme",n)}catch(e){}upd()}})();</script></div></body></html>';
}

function render_panel(array $db, string $msg): void {
    $devs = $db['devices'] ?? [];
    $servers = $db['servers'] ?? [];
    $now = time();
    // Cada aparato con la app abierta avisa cada 4 minutos: si no se sabe nada en 6, ya no está en uso
    $online = fn($d) => $now - (int)($d['seen'] ?? 0) < 6 * 60;
    $watching = fn($d) => $online($d) && ($d['playing'] ?? '') !== '';
    $count = fn($f) => count(array_filter($devs, $f));
    $nAll = count($devs);
    $nOn = $count($online);
    $nPlay = $count($watching);
    $nAllowed = $count(fn($d) => ($d['status'] ?? '') === 'allowed');
    $nPending = $count(fn($d) => ($d['status'] ?? 'pending') === 'pending');
    $nBlocked = $count(fn($d) => ($d['status'] ?? '') === 'blocked');
    // Aparatos por servidor
    $use = [];
    foreach ($devs as $d) { $s = strtolower($d['server'] ?? ''); if ($s !== '') $use[$s] = ($use[$s] ?? 0) + 1; }
    uasort($devs, function ($x, $y) {
        $px = ($x['status'] ?? 'pending') === 'pending' ? 0 : 1; $py = ($y['status'] ?? 'pending') === 'pending' ? 0 : 1;
        return [$px, -(int)($x['seen'] ?? 0)] <=> [$py, -(int)($y['seen'] ?? 0)];
    });
    $kinds = ['tv' => ['📺', 'Tele'], 'movil' => ['📱', 'Móvil'], 'windows' => ['💻', 'Windows']];
    $st = ['allowed' => ['Permitido', 'ok'], 'blocked' => ['Bloqueado', 'bad'], 'pending' => ['Esperando', 'warn']];

    echo '<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">'
        . '<meta name="robots" content="noindex"><title>Noir+ · Control</title><script>try{document.documentElement.dataset.theme=localStorage.getItem("noirTheme")||"dark"}catch(e){}</script><style>
:root{--bg:#08080a;--card:#121215;--card2:#18181c;--line:#26262c;--tx:#f2f2f4;--sub:#9a9aa3;--acc:#e0a43a;--ok:#3ecf8e;--warn:#f5b941;--bad:#ef5b5b;--blue:#5b9cf5;--in:#0c0c0f;--det:#0e0e11;--hov:#15151a;--badbg:#2a1212;--accbg:#2a2312;--bluebg:#11233a}
[data-theme=light]{--bg:#f4f4f6;--card:#ffffff;--card2:#f0f0f3;--line:#e2e2e8;--tx:#16161a;--sub:#6b6b76;--acc:#c98a1d;--ok:#1f9d63;--warn:#c27c00;--bad:#d23a3a;--blue:#2f6fd6;--in:#ffffff;--det:#fafafb;--hov:#f6f6f8;--badbg:#fde8e8;--accbg:#fbf0dc;--bluebg:#e3edfb}
body{transition:background .2s,color .2s}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--tx);font:14px/1.45 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,Inter,sans-serif}
.wrap{max-width:1240px;margin:auto;padding:22px 18px 60px}
header{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;margin-bottom:18px}
.brand{display:flex;align-items:center;gap:12px}.logo{width:38px;height:38px;border-radius:10px;background:linear-gradient(135deg,#e0a43a,#b5651d);display:grid;place-items:center;font-weight:800;color:#000}
h1{font-size:20px;margin:0;font-weight:700;letter-spacing:-.2px}.muted{color:var(--sub)}.small{font-size:12px}
.flash{background:var(--card2);border:1px solid var(--line);border-left:3px solid var(--acc);border-radius:12px;padding:12px 14px;margin:0 0 16px}
.kpis{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:10px;margin-bottom:16px}
.kpi{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:14px 16px;cursor:pointer;transition:.15s}.kpi:hover{border-color:#3a3a42}
.kpi b{display:block;font-size:26px;font-weight:700;margin-top:2px}.kpi.ok b{color:var(--ok)}.kpi.warn b{color:var(--warn)}.kpi.bad b{color:var(--bad)}.kpi.blue b{color:var(--blue)}
.grid2{display:grid;grid-template-columns:1fr;gap:12px;margin-bottom:16px}@media(min-width:900px){.grid2{grid-template-columns:1.2fr 1fr}}
.panel{background:var(--card);border:1px solid var(--line);border-radius:16px;padding:16px}
.panel h2{font-size:14px;margin:0 0 10px;font-weight:700;text-transform:uppercase;letter-spacing:.6px;color:var(--sub)}
.srv{display:flex;align-items:center;gap:10px;padding:8px 0;border-top:1px solid var(--line)}.srv:first-of-type{border-top:0}
.num{min-width:26px;height:26px;border-radius:8px;background:var(--card2);display:grid;place-items:center;font-weight:700;font-size:12px}
.bar{flex:1;height:6px;border-radius:6px;background:var(--card2);overflow:hidden}.bar i{display:block;height:100%;background:var(--blue)}
textarea,input[type=text],input[name=label],input[type=search]{width:100%;background:var(--in);color:var(--tx);border:1px solid var(--line);border-radius:10px;padding:10px 12px;font:13px ui-monospace,Menlo,Consolas,monospace;outline:none}
textarea:focus,input:focus{border-color:var(--acc)}
.btn{display:inline-flex;align-items:center;gap:6px;border:1px solid var(--line);background:var(--card2);color:var(--tx);padding:8px 14px;border-radius:999px;font:600 13px inherit;font-family:inherit;cursor:pointer;text-decoration:none;white-space:nowrap}
.btn:hover{border-color:#44444c}.btn.pri{background:var(--acc);color:#000;border-color:var(--acc)}.btn.ok{color:var(--ok)}.btn.bad{color:var(--bad)}
.tools{display:flex;gap:8px;flex-wrap:wrap;align-items:center;margin:4px 0 12px}.tools input{flex:1;min-width:200px;font-family:inherit;font-size:14px}
.chip{padding:7px 12px;border-radius:999px;border:1px solid var(--line);background:transparent;color:var(--sub);cursor:pointer;font:600 12px inherit;font-family:inherit}.chip.on{background:var(--tx);color:var(--bg);border-color:var(--tx)}
.dev{background:var(--card);border:1px solid var(--line);border-radius:16px;margin-bottom:10px;overflow:hidden}
.row{display:grid;grid-template-columns:minmax(220px,2fr) 110px minmax(160px,1.4fr) minmax(120px,1fr) minmax(140px,1.2fr) 100px 24px;gap:12px;align-items:center;padding:14px 16px;cursor:pointer}
.row:hover{background:var(--hov)}.name{font-weight:700;font-size:15px}.ic{font-size:20px;margin-right:10px}
.badge{display:inline-flex;align-items:center;gap:6px;padding:3px 10px;border-radius:999px;font-size:12px;font-weight:700;background:var(--card2)}
.badge.ok{color:var(--ok)}.badge.warn{color:var(--warn)}.badge.bad{color:var(--bad)}.dot{width:8px;height:8px;border-radius:50%;background:#55555c;display:inline-block}.dot.on{background:var(--ok);box-shadow:0 0 8px var(--ok)}
.tag{font-size:11px;font-weight:700;padding:2px 7px;border-radius:6px;background:var(--accbg);color:var(--acc);margin-left:6px}
.mono{font-family:ui-monospace,Menlo,Consolas,monospace;font-size:12.5px}
.det{display:none;border-top:1px solid var(--line);padding:16px;background:var(--det)}.dev.open .det{display:block}.dev.open .chev{transform:rotate(90deg)}
.chev{transition:.15s;color:var(--sub)}
.dgrid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,300px),1fr));gap:14px}
.kv{display:grid;grid-template-columns:max-content minmax(0,1fr);gap:5px 14px;font-size:13px}.kv span{min-width:0;overflow-wrap:anywhere}.kv span:nth-child(odd){color:var(--sub);white-space:nowrap}
.box{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:14px;min-width:0;overflow:hidden}
.box form{min-width:0}.box select,.box input,.box textarea{max-width:100%;min-width:0}
.hist li{overflow-wrap:anywhere}
.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:1px;background:var(--line);border:1px solid var(--line);border-radius:12px;overflow:hidden;margin-bottom:14px}
.stat{background:var(--card);padding:10px 12px;min-width:0}.stat span{display:block;color:var(--sub);font-size:11px;text-transform:uppercase;letter-spacing:.5px}
.stat b{display:block;font-size:15px;margin-top:3px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.stat small{display:block;color:var(--sub);font-size:12px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.tabs{display:flex;gap:4px;border-bottom:1px solid var(--line);margin-bottom:14px;overflow-x:auto}
.tab{background:none;border:0;border-bottom:2px solid transparent;color:var(--sub);padding:9px 14px;font:600 13px inherit;font-family:inherit;cursor:pointer;white-space:nowrap}
.tab.on{color:var(--tx);border-bottom-color:var(--acc)}.pane{display:none}.pane.on{display:block}
.frow{display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin-top:8px}.frow label{flex:0 0 130px;color:var(--sub);font-size:13px}.frow select,.frow input{flex:1 1 160px}
.box.danger{border-color:var(--badbg)}.box h3{margin:0 0 8px;font-size:13px}
.actions{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:14px}
.hist{font-size:12.5px;margin:0;padding-left:18px}.hist li{margin:3px 0}
.empty{padding:30px;text-align:center;color:var(--sub)}
.pgnav{display:flex;gap:6px;overflow-x:auto;margin:0 0 16px;padding:4px;background:var(--card);border:1px solid var(--line);border-radius:14px}
.pgnav button{flex:0 0 auto;border:0;background:none;color:var(--sub);padding:9px 14px;border-radius:10px;font:600 13px inherit;font-family:inherit;cursor:pointer;white-space:nowrap}
.pgnav button.on{background:var(--card2);color:var(--tx)}.pgnav b,.cnt{display:inline-block;min-width:18px;padding:0 6px;border-radius:9px;background:var(--line);color:var(--tx);font-size:11px;margin-left:4px;text-align:center}
.cnt{background:var(--warn);color:#000}.pg{display:none}.pg.on{display:block}
[data-theme=light] .btn.pri{background:#16161a;border-color:#16161a;color:#fff}[data-theme=light] .btn.pri:hover{background:#2b2b31}
.ugrid{display:grid;grid-template-columns:repeat(auto-fill,minmax(220px,1fr));gap:10px}
.ucard{background:var(--card2);border:1px solid var(--line);border-radius:12px;padding:12px;cursor:pointer}.ucard:hover,.ucard.on{border-color:var(--acc)}
.now{display:block;max-width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:12px;color:var(--tx)}
@media(max-width:860px){.row{grid-template-columns:1fr auto;gap:6px}.row .c-srv,.row .c-acc,.row .c-geo,.row .c-seen{grid-column:1/-1;font-size:12.5px}.row .c-st{justify-self:end}.chev{display:none}.hdr{display:none}}
.hdr{display:grid;grid-template-columns:minmax(220px,2fr) 110px minmax(160px,1.4fr) minmax(120px,1fr) minmax(140px,1.2fr) 100px 24px;gap:12px;padding:0 16px 8px;color:var(--sub);font-size:11px;font-weight:700;text-transform:uppercase;letter-spacing:.6px}
</style></head><body><div class="wrap">';

    echo '<header><div class="brand"><div class="logo">N+</div><div><h1>Noir+ · Centro de control</h1><div class="muted small">Solo tú tienes este enlace · actualizado ' . date('d/m/Y H:i') . ' · '
        . '<a class="muted" href="' . h(link_for('list')) . '">recargar</a></div></div></div>'
        . '<div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap">'
        . (function () use ($db) { $cl = $db['clients'] ?? []; $soon = count(array_filter($cl, fn($c) => client_renew($c) > 0 && client_renew($c) - time() < 30 * 86400));
            return '<a class="btn" target="_blank" rel="noopener" href="' . h(link_for('clients')) . '">📋 Listas' . ($soon ? ' <b class="cnt">' . $soon . '</b>' : '') . ' ↗</a>'; })()
        . '<button class="btn" id="theme">☀️ Modo claro</button></div></header>';
    if ($msg !== '') echo '<div class="flash">' . $msg . '</div>';

    echo '<div class="kpis">'
        . '<div class="kpi" data-f="all"><span class="muted small">Aparatos</span><b>' . $nAll . '</b></div>'
        . '<div class="kpi ok" data-f="on"><span class="muted small">En uso ahora</span><b>' . $nOn . '</b></div>'
        . '<div class="kpi blue" data-f="play"><span class="muted small">Reproduciendo</span><b>' . $nPlay . '</b></div>'
        . '<div class="kpi" data-f="allowed"><span class="muted small">Permitidos</span><b>' . $nAllowed . '</b></div>'
        . '<div class="kpi warn" data-f="pending"><span class="muted small">Esperando permiso</span><b>' . $nPending . '</b></div>'
        . '<div class="kpi bad" data-f="blocked"><span class="muted small">Bloqueados</span><b>' . $nBlocked . '</b></div>'
        . '<div class="kpi blue"><span class="muted small">Servidores</span><b>' . count($servers) . '</b></div></div>';

    // Pestañas del panel (la elegida se recuerda en este navegador)
    echo '<nav class="pgnav">'
        . '<button data-pg="dev" class="on">📺 Aparatos <b>' . $nAll . '</b></button>'
        . '<button data-pg="users">👤 Usuarios y cuentas</button>'
        . '<button data-pg="srv">🌐 Servidores' . (!empty($db['best']) ? '' : ($servers ? ' <b style="background:var(--bad);color:#fff">!</b>' : '')) . '</button>'
        . '<button data-pg="msg">🔔 Avisos y mensajes</button>'
        . '<button data-pg="log">🕑 Actividad</button></nav>';
    echo '<section class="pg" data-pg="srv">';
    // Servidores: lista ordenada, cuántos aparatos usan cada uno y edición
    // Servidores: estado de la última comprobación, cuál es el recomendado y cuántos aparatos usa cada uno
    $health = $db['health'] ?? [];
    $best = $db['best'] ?? '';
    $hAt = (int)($db['healthAt'] ?? 0);
    echo '<div class="grid2"><div class="panel"><div style="display:flex;justify-content:space-between;align-items:center;gap:10px;margin-bottom:6px"><h2 style="margin:0">Servidores del proveedor</h2>'
        . '<a class="btn" href="' . h(link_for('check')) . '">🔎 Comprobar ahora</a></div>'
        . '<div class="muted small" style="margin-bottom:8px">' . ($hAt ? 'Última comprobación automática: ' . ago($hAt) . ' · se repite cada 10 min' : 'Aún sin comprobar') . '</div>';
    if (!$servers) echo '<div class="muted">Todavía no hay ninguno. Pégalos a la derecha.</div>';
    $max = max(1, max($use ?: [0]));
    foreach ($servers as $i => $s) {
        $n = $use[strtolower($s)] ?? 0;
        $hh = $health[$s] ?? null;
        if (!$hh) $hst = '<span class="muted">⏳ sin comprobar</span>';
        elseif (!empty($hh['ok'])) $hst = '<span style="color:var(--ok)">● Funciona</span> <span class="muted">· ' . (int)$hh['ms'] . ' ms · ' . h($hh['why']) . '</span>';
        else $hst = '<span style="color:var(--bad)">● No funciona</span> <span class="muted">· ' . h($hh['why']) . (!empty($hh['lastOk']) ? ' · funcionó ' . ago((int)$hh['lastOk']) : '') . '</span>';
        $isBest = $s === $best;
        echo '<div class="srv"' . ($isBest ? ' style="background:#e0a43a14;border-radius:10px;padding:8px"' : '') . '><div class="num"' . ($isBest ? ' style="background:var(--acc);color:#000"' : '') . '>' . ($i + 1) . '</div>'
            . '<div style="min-width:0;flex:1.6"><div class="mono" style="overflow:hidden;text-overflow:ellipsis">' . h(host_of($s))
            . ($isBest ? ' <span class="tag">⭐ RECOMENDADO</span>' : '') . '</div>'
            . '<div class="small">' . $hst . '</div>'
            . (function () use ($db, $s) { $q = q_sum($db['quality'][$s] ?? []); $g = q_grade($q);
                return '<div class="small" style="color:' . ($g === 'mala' ? 'var(--bad)' : ($g === 'regular' ? 'var(--warn)' : 'var(--sub)')) . '">📶 24 h: ' . h(q_text($q)) . ($g ? ' · calidad ' . $g : '') . '</div>'; })()
            . '<div class="muted small">' . ($i === 0 ? 'Principal' : 'Reserva') . ' · ' . $n . ' aparato' . ($n === 1 ? '' : 's') . ' lo usan</div></div>'
            . '<div class="bar"><i style="width:' . round($n / $max * 100) . '%"></i></div></div>';
    }
    echo '<div class="small" style="margin-top:10px;background:var(--card2);border-radius:10px;padding:10px 12px;line-height:1.5">'
        . '<b>Cómo funciona:</b> cada 10 minutos este panel entra en cada servidor ' . (!empty($db['probe']['user']) ? 'con tu cuenta de prueba (igual que lo haría la app)' : 'sin cuenta') . ' y mira si funciona y cuánto tarda. '
        . 'El <b>recomendado</b> es el primero de tu lista que funciona. Cuando cambia, los aparatos se pasan solos a ese servidor la próxima vez que avisan (como mucho en 4 minutos), '
        . 'después de comprobar que su cuenta entra; si están reproduciendo, esperan a que terminen. '
        . ($best ? 'Ahora mismo se recomienda <b>' . h(host_of($best)) . '</b>.' : ($servers && $hAt ? '<span style="color:var(--bad)">Ahora mismo ninguno funciona: los aparatos se quedan en el que tienen.</span>' : '')) . '</div>';
    $outside = array_diff(array_keys($use), array_map('strtolower', $servers));
    foreach ($outside as $s) echo '<div class="srv"><div class="num" style="color:var(--warn)">?</div><div style="flex:1"><div class="mono">' . h(host_of($s)) . '</div><div class="muted small">No está en tu lista · ' . $use[$s] . ' aparato(s)</div></div></div>';
    echo '</div>'
        . '<div class="panel"><h2>Editar servidores</h2><form method="post" action="' . h(link_for('servers')) . '">'
        . '<textarea name="servers" rows="6" placeholder="Una dirección por línea&#10;http://servidor1.com:8080&#10;servidor2.net:80">' . h(implode("\n", $servers)) . '</textarea>'
        . '<div style="display:flex;justify-content:space-between;align-items:center;margin-top:10px;gap:10px"><span class="muted small">El orden importa: el primero es el principal.</span>'
        . '<button class="btn pri">Guardar servidores</button></div></form>'
        . '<h2 style="margin-top:18px">Cuenta de prueba</h2>'
        . (!empty($db['probe']['user'])
            ? '<p class="small" style="margin:0 0 8px">Se comprueba con <b class="mono">' . h($db['probe']['user']) . '</b> · contraseña ' . h(mask((string)($db['probe']['pass'] ?? ''))) . '. Así la prueba es real: «tu cuenta entra en este servidor».</p>'
            : '<p class="small" style="margin:0 0 8px;color:var(--warn)">Sin cuenta de prueba, algunos proveedores no responden y no se puede saber si funcionan. Pega aquí el enlace M3U de una de tus cuentas.</p>')
        . '<form method="post" action="' . h(link_for('probe')) . '"><textarea name="link" rows="2" placeholder="Enlace M3U del proveedor (con username= y password=). Vacío para quitarla."></textarea>'
        . '<div style="display:flex;justify-content:space-between;align-items:center;margin-top:8px;gap:10px"><span class="muted small">Se guarda solo en tu servidor; nunca va a las apps ni a GitHub.</span><button class="btn">Guardar cuenta</button></div></form>'
        . '</div></div>';

    echo '</section><section class="pg" data-pg="users">';
    // Usuarios: cada persona con sus aparatos
    $users = $db['users'] ?? [];
    echo '<div class="panel" style="margin-bottom:16px"><h2>Usuarios</h2><div class="ugrid">';
    foreach ($users as $uid => $u) {
        $mine = array_filter($devs, fn($d) => ($d['owner'] ?? '') === $uid);
        $uOn = count(array_filter($mine, $online)); $uPlay = count(array_filter($mine, $watching));
        echo '<div class="ucard" data-f="u:' . h($uid) . '"><div style="display:flex;justify-content:space-between;gap:8px;align-items:flex-start"><div style="min-width:0">'
            . '<div class="name">👤 ' . h($u['name']) . '</div>' . (!empty($u['note']) ? '<div class="muted small">' . h($u['note']) . '</div>' : '') . '</div>'
            . '<a class="muted small" href="' . h(link_for('user_del', $uid)) . '" onclick="event.stopPropagation();return confirm(\'¿Borrar el usuario «' . h(addslashes($u['name'])) . '»? Sus aparatos no se bloquean, solo quedan sin usuario.\')">borrar</a></div>'
            . '<div class="small" style="margin-top:8px">' . count($mine) . ' aparato' . (count($mine) === 1 ? '' : 's')
            . ($uOn ? ' · <span style="color:var(--ok)">' . $uOn . ' en uso</span>' : '') . ($uPlay ? ' · <span style="color:var(--blue)">▶ ' . $uPlay . '</span>' : '') . '</div>'
            . '<div class="muted small" style="margin-top:4px">' . h(implode(' · ', array_map(fn($d) => trim((string)($d['label'] ?? '')) ?: ($d['name'] ?? 'Aparato'), $mine)) ?: 'Sin aparatos todavía') . '</div>'
            . (function () use ($mine) {
                $acc = null; foreach ($mine as $d) if (!empty($d['account']) && (!$acc || (int)$d['account']['at'] > (int)$acc['at'])) $acc = $d['account'];
                return $acc ? '<div class="small" style="margin-top:6px">' . acc_text($acc) . '</div>'
                    : ($mine ? '<div class="muted small" style="margin-top:6px">Cuenta: sin datos (actualiza la app de sus aparatos)</div>' : '');
            })()
            . '</div>';
    }
    $noOwner = count(array_filter($devs, fn($d) => empty($d['owner']) || !isset($users[$d['owner']])));
    if ($noOwner) echo '<div class="ucard" data-f="nouser"><div class="name muted">Sin usuario</div><div class="small" style="margin-top:8px">' . $noOwner . ' aparato' . ($noOwner === 1 ? '' : 's') . '</div><div class="muted small" style="margin-top:4px">Asígnalos desde la ficha de cada aparato.</div></div>';
    echo '</div><form method="post" action="' . h(link_for('user_add')) . '" style="display:flex;gap:8px;flex-wrap:wrap;margin-top:12px">'
        . '<input type="text" name="name" maxlength="40" required placeholder="Nuevo usuario (p. ej. Mamá)" style="flex:1;min-width:160px;font-family:inherit;font-size:14px">'
        . '<input type="text" name="note" maxlength="120" placeholder="Nota (opcional)" style="flex:2;min-width:180px;font-family:inherit;font-size:14px">'
        . '<button class="btn pri">Crear usuario</button></form></div>';

    // Cuentas del proveedor: todas a la vez, con caducidad, pantallas y quién las usa
    $accs = [];
    foreach ($devs as $id => $d) {
        $u = trim((string)($d['user'] ?? ''));
        if ($u === '' || $u === 'Lista M3U') continue;
        $accs[$u]['devs'][] = $d;
        if (!empty($d['account']) && (empty($accs[$u]['acc']) || (int)$d['account']['at'] > (int)$accs[$u]['acc']['at'])) $accs[$u]['acc'] = $d['account'];
    }
    uasort($accs, fn($x, $y) => ((int)($x['acc']['exp'] ?? PHP_INT_MAX)) <=> ((int)($y['acc']['exp'] ?? PHP_INT_MAX)));
    echo '<div class="panel" style="margin-bottom:16px"><h2>Cuentas del proveedor (' . count($accs) . ')</h2>';
    if (!$accs) echo '<p class="muted small">Todavía ningún aparato ha enviado su cuenta.</p>';
    else echo '<div style="overflow-x:auto"><table style="width:100%;border-collapse:collapse;font-size:13px;min-width:620px">'
        . '<tr class="muted" style="text-align:left;font-size:11px;text-transform:uppercase;letter-spacing:.5px"><th style="padding:6px 8px">Cuenta</th><th style="padding:6px 8px">Estado</th><th style="padding:6px 8px">Caducidad</th><th style="padding:6px 8px">Conexiones a la vez</th><th style="padding:6px 8px">Quién la usa</th></tr>';
    foreach ($accs as $u => $x) {
        $a = $x['acc'] ?? null;
        $who = [];
        foreach ($x['devs'] as $d) {
            $o = (!empty($d['owner']) && isset($users[$d['owner']])) ? $users[$d['owner']]['name'] : '';
            $who[] = ($o !== '' ? '👤 ' . $o . ' · ' : '') . (trim((string)($d['label'] ?? '')) ?: ($d['name'] ?? 'Aparato'));
        }
        if ($a) {
            $exp = (int)$a['exp']; $days = $exp ? (int)ceil(($exp - time()) / 86400) : null;
            $col = $days !== null && $days <= 7 ? 'var(--bad)' : ($days !== null && $days <= 30 ? 'var(--warn)' : 'var(--ok)');
            $expTxt = $exp ? '<span style="color:' . $col . '">' . date('d/m/Y', $exp) . '</span> <span class="muted">(' . ($days < 0 ? 'caducada' : ($days === 0 ? 'hoy' : $days . ' días')) . ')</span>' : 'Sin caducidad';
            $max = (int)$a['max']; $act = (int)$a['act']; $nd = count($x['devs']);
            // Arriba: conexiones a la vez (viendo ahora / contratadas). Debajo, en pequeño: cuántos aparatos tienen la cuenta
            $scr = $max ? '<span style="color:' . ($act >= $max ? 'var(--bad)' : 'var(--tx)') . ';font-weight:700">' . $act . ' / ' . $max . '</span>'
                . ($act >= $max ? ' <span class="tag" style="background:var(--badbg);color:var(--bad)">al límite</span>' : '')
                . '<br><span class="small" style="color:' . ($nd > $max ? 'var(--warn)' : 'var(--sub)') . '">' . $nd . ' aparato' . ($nd === 1 ? '' : 's') . ' con esta cuenta</span>' : '—';
            $stTxt = h($a['st'] ?: '—') . ' <span class="muted small">· ' . ago((int)$a['at']) . '</span>';
        } else { $expTxt = '<span class="muted">—</span>'; $scr = '<span class="muted">—</span>'; $stTxt = '<span class="muted small">Sin datos: actualiza la app de sus aparatos</span>'; }
        echo '<tr style="border-top:1px solid var(--line)"><td style="padding:8px" class="mono">' . h($u) . '</td><td style="padding:8px">' . $stTxt . '</td><td style="padding:8px">' . $expTxt . '</td>'
            . '<td style="padding:8px">' . $scr . '</td><td style="padding:8px" class="small">' . h(implode(' · ', $who)) . '</td></tr>';
    }
    if ($accs) echo '</table></div>';
    echo '<p class="muted small" style="margin:8px 0 0">«Conexiones a la vez»: las que se están usando ahora mismo / las contratadas; debajo, cuántos aparatos tienen esa cuenta (en naranja si son más que las contratadas: conviene vigilarla). «Viendo ahora»: las que el proveedor dice que están en uso en este momento. Se actualiza cada 30 minutos. Ordenadas por la que caduca antes.</p></div>';

    echo '</section><section class="pg" data-pg="msg">';
    // Avisos al móvil (ntfy)
    $topic = ntfy_topic();
    echo '<details open class="panel" style="margin-bottom:16px"><summary style="cursor:pointer;list-style:none;display:flex;justify-content:space-between;align-items:center"><h2 style="margin:0">📱 Avisos al móvil</h2><span class="muted small">tocar para configurar</span></summary>'
        . '<ol class="small" style="line-height:1.7;margin:10px 0;padding-left:20px">'
        . '<li>Instala la app gratuita <b>ntfy</b> (Google Play o App Store).</li>'
        . '<li>Pulsa <b>+</b> (Suscribirse a un tema) y escribe exactamente: <b class="mono" style="user-select:all">' . h($topic) . '</b> (deja el servidor por defecto, ntfy.sh).</li>'
        . '<li>Pulsa el botón de abajo para probarlo.</li></ol>'
        . '<p class="small muted" style="margin:0 0 10px">Te avisa de aparatos nuevos (con botones Permitir / Bloquear), de los bloqueados por ser de fuera de España, de caídas de servidores, de cortes y de cuentas a punto de caducar. El nombre del canal es tu clave: no lo compartas.</p>'
        . '<a class="btn pri" href="' . h(link_for('ntfytest')) . '">Enviar aviso de prueba</a></details>';

    // Mensajes a los usuarios
    $msgs = array_reverse($db['msgs'] ?? []);
    $toOpts = '<option value="all">Todos los aparatos</option>';
    foreach ($users as $uid => $u) $toOpts .= '<option value="user:' . h($uid) . '">👤 ' . h($u['name']) . '</option>';
    echo '<div class="panel" style="margin-bottom:16px"><h2>Mensajes en pantalla</h2>'
        . '<form method="post" action="' . h(link_for('msg')) . '" style="display:flex;gap:8px;flex-wrap:wrap">'
        . '<select name="to" style="flex:0 1 200px;background:var(--in);color:var(--tx);border:1px solid var(--line);border-radius:10px;padding:9px;font-family:inherit;font-size:14px">' . $toOpts . '</select>'
        . '<input type="text" name="text" maxlength="400" required placeholder="P. ej.: Esta noche hay mantenimiento de 2 a 3" style="flex:1;min-width:200px;font-family:inherit;font-size:14px">'
        . '<button class="btn pri">Enviar</button></form>';
    foreach (array_slice($msgs, 0, 6) as $m) {
        $to = $m['to'] === 'all' ? 'Todos' : (substr($m['to'], 0, 5) === 'user:' ? '👤 ' . ($users[substr($m['to'], 5)]['name'] ?? 'usuario borrado') : '📺 ' . (trim((string)($devs[substr($m['to'], 4)]['label'] ?? '')) ?: ($devs[substr($m['to'], 4)]['name'] ?? 'aparato')));
        echo '<div style="display:flex;gap:10px;align-items:center;padding:8px 0;border-top:1px solid var(--line);font-size:13px"><span style="flex:1;min-width:0;overflow-wrap:anywhere">' . h($m['text']) . '</span>'
            . '<span class="muted small" style="white-space:nowrap">' . h($to) . ' · ' . count($m['reads'] ?? []) . ' leído' . (count($m['reads'] ?? []) === 1 ? '' : 's') . ' · ' . ago((int)$m['at']) . '</span>'
            . '<a class="muted small" href="' . h(link_for('msgdel', $m['id'])) . '">retirar</a></div>';
    }
    echo '</div>';

    echo '</section><section class="pg" data-pg="log">';
    // Actividad reciente
    $log = array_reverse($db['log'] ?? []);
    echo '<details open class="panel" style="margin-bottom:16px"><summary style="cursor:pointer;list-style:none;display:flex;justify-content:space-between;align-items:center">'
        . '<h2 style="margin:0">Actividad reciente</h2><span class="muted small">' . count($log) . ' sucesos · tocar para ver</span></summary>'
        . ($log ? '<div style="margin-top:10px;max-height:340px;overflow:auto">' . implode('', array_map(fn($e) => '<div style="display:flex;gap:10px;padding:6px 0;border-top:1px solid var(--line);font-size:13px">'
            . '<span style="width:22px;text-align:center">' . h($e[1]) . '</span><span style="flex:1;min-width:0;overflow-wrap:anywhere">' . h($e[2]) . '</span>'
            . '<span class="muted small" style="white-space:nowrap">' . date('d/m H:i', (int)$e[0]) . '</span></div>', array_slice($log, 0, 60))) . '</div>'
            : '<p class="muted small">Aquí irán apareciendo aparatos nuevos, permisos, cambios de servidor y caídas.</p>')
        . '</details>';

    echo '</section><section class="pg on" data-pg="dev">';
    // Aparatos
    echo '<div class="tools"><input type="search" id="q" placeholder="Buscar por nombre, usuario, servidor, ciudad, IP…">'
        . '<button class="chip on" data-f="all">Todos</button><button class="chip" data-f="on">En uso</button><button class="chip" data-f="play">Reproduciendo</button><button class="chip" data-f="pending">Esperando</button>'
        . '<button class="chip" data-f="allowed">Permitidos</button><button class="chip" data-f="blocked">Bloqueados</button><button class="chip" data-f="admin">Desarrollador</button></div>';
    echo '<div class="hdr"><span>Aparato</span><span>Estado</span><span>Servidor en uso</span><span>Cuenta</span><span>Ubicación</span><span>Ahora</span><span></span></div>';
    if (!$devs) echo '<div class="panel empty">Todavía no se ha conectado ningún aparato.</div>';
    foreach ($devs as $id => $d) {
        $status = $d['status'] ?? 'pending';
        [$stTxt, $stCls] = $st[$status] ?? ['—', ''];
        [$ico, $kindTxt] = $kinds[$d['kind'] ?? ''] ?? ['🖥', $d['kind'] ?? 'Aparato'];
        $label = trim((string)($d['label'] ?? ''));
        $name = $label !== '' ? $label : ($d['name'] ?? 'Aparato');
        $srv = (string)($d['server'] ?? '');
        $idx = $srv !== '' ? array_search(strtolower($srv), array_map('strtolower', $servers), true) : false;
        $srvHtml = $srv === '' ? '<span class="muted">— (versión antigua o sin cuenta)</span>'
            : '<span class="mono">' . h(host_of($srv)) . '</span>' . ($idx !== false ? '<span class="tag" style="background:var(--bluebg);color:var(--blue)">nº ' . ($idx + 1) . '</span>' : '<span class="tag">fuera de lista</span>');
        $g = $d['geo'] ?? [];
        $place = implode(', ', array_filter([$g['city'] ?? '', $g['country'] ?? '']));
        $on = $online($d);
        $search = strtolower(implode(' ', [$name, $d['name'] ?? '', $d['user'] ?? '', $srv, $place, $g['isp'] ?? '', $d['ip'] ?? '', $kindTxt, $d['ver'] ?? '']));
        $play = $watching($d) ? (string)$d['playing'] : '';
        $owner = (!empty($d['owner']) && isset($users[$d['owner']])) ? $d['owner'] : '';
        $flags = implode(' ', array_filter([$status, $on ? 'on' : '', $play !== '' ? 'play' : '', !empty($d['admin']) ? 'admin' : '', $owner !== '' ? 'u:' . $owner : 'nouser']));
        $search .= ' ' . strtolower($owner !== '' ? $users[$owner]['name'] : '') . ' ' . strtolower((string)($d['title'] ?? ''));
        echo '<div class="dev" data-s="' . h($search) . '" data-f="' . h($flags) . '">'
            . '<div class="row" onclick="this.parentNode.classList.toggle(\'open\')">'
            . '<div style="display:flex;align-items:center;min-width:0"><span class="ic">' . $ico . '</span><div style="min-width:0">'
            // Arriba el usuario (si tiene); debajo, el aparato que está usando
            . '<div class="name">' . ($owner !== '' ? '👤 ' . h($users[$owner]['name']) : h($name))
            . (!empty($d['admin']) ? '<span class="tag">DEV</span>' : '') . (!empty($d['offer']) ? '<span class="tag">cuenta enviada</span>' : '') . (!empty($d['forceServer']) ? '<span class="tag">📌 servidor fijado</span>' : '') . (!empty($d['autoBlocked']) && $status === 'blocked' ? '<span class="tag" style="background:var(--badbg);color:var(--bad)">🌍 fuera de España</span>' : '') . '</div>'
            . '<div class="muted small">' . ($owner !== '' ? '<span style="color:var(--tx)">' . h($name) . '</span> · ' : '')
            . h($kindTxt) . ($label !== '' && $owner === '' ? ' · ' . h($d['name'] ?? '') : '') . ' · v' . h($d['ver'] ?? '?') . '</div></div></div>'
            . '<div class="c-st"><span class="badge ' . $stCls . '">' . $stTxt . '</span></div>'
            . '<div class="c-srv">' . $srvHtml . '</div>'
            . '<div class="c-acc"><span class="mono">' . h($d['user'] ?? '—') . '</span>'
            . (!empty($d['account']) ? (function ($a) { $exp = (int)$a['exp']; $days = $exp ? (int)ceil(($exp - time()) / 86400) : null;
                return '<span class="now" style="color:' . ($days !== null && $days <= 7 ? 'var(--bad)' : ($days !== null && $days <= 30 ? 'var(--warn)' : 'var(--sub)')) . '">'
                    . ($exp ? 'caduca ' . date('d/m/y', $exp) : 'sin caducidad') . '</span>'; })($d['account']) : '')
            . '</div>'
            . '<div class="c-geo">' . h($place ?: '—') . (!empty($g['hosting']) ? ' <span class="tag" style="color:var(--bad);background:var(--badbg)">centro de datos</span>' : '') . '</div>'
            . '<div class="c-seen"><span class="dot' . ($on ? ' on' : '') . '"></span> ' . ($play !== '' ? '<b style="color:var(--blue)">▶ ' . h($play) . '</b>' . (!empty($d['title']) ? '<span class="now" title="' . h($d['title']) . '">' . h($d['title']) . '</span>' : '') : ($on ? 'en uso' : ago((int)($d['seen'] ?? 0)))) . '</div>'
            . '<div class="chev">›</div></div>';

        // ───── Detalle del aparato: resumen arriba y pestañas (Resumen · Rendimiento · Servidor y cuenta · Control) ─────
        $q = q_sum($d['quality'] ?? []); $qg = q_grade($q); $q1 = q_sum($d['quality'] ?? [], 1);
        $sp = $d['speed'] ?? null; $spReq = $d['speedReq'] ?? null;
        $fs = (string)($d['forceServer'] ?? '');
        $acc = $d['account'] ?? null;
        $gradeCol = $qg === 'mala' ? 'var(--bad)' : ($qg === 'regular' ? 'var(--warn)' : ($qg === 'buena' ? 'var(--ok)' : 'var(--sub)'));
        $spTxt = $sp ? ($sp['mbps'] === 'busy' ? 'No se hizo' : ($sp['mbps'] === 'err' ? 'Falló' : h($sp['mbps']) . ' Mbps')) : '—';
        $expTxt = '—'; $expCol = 'var(--tx)';
        if ($acc) { $exp = (int)$acc['exp']; $days = $exp ? (int)ceil(($exp - time()) / 86400) : null;
            $expTxt = $exp ? date('d/m/Y', $exp) : 'Sin caducidad'; $expCol = $days !== null && $days <= 7 ? 'var(--bad)' : ($days !== null && $days <= 30 ? 'var(--warn)' : 'var(--tx)'); }
        $sel = 'style="width:100%;min-width:0;background:var(--in);color:var(--tx);border:1px solid var(--line);border-radius:10px;padding:9px;font-family:inherit;font-size:14px"';
        $stat = fn($label, $value, $sub = '', $col = 'var(--tx)') => '<div class="stat"><span>' . $label . '</span><b style="color:' . $col . '">' . $value . '</b>' . ($sub !== '' ? '<small>' . $sub . '</small>' : '') . '</div>';

        echo '<div class="det">';
        // Cifras clave
        echo '<div class="stats">'
            . $stat('Estado', $stTxt, !empty($d['admin']) ? 'Desarrollador' : '', $stCls === 'ok' ? 'var(--ok)' : ($stCls === 'bad' ? 'var(--bad)' : 'var(--warn)'))
            . $stat('Ahora', $play !== '' ? '▶ ' . h($play) : ($on ? 'App abierta' : 'Sin conectar'), $play !== '' ? h((string)($d['title'] ?? '')) : ago((int)($d['seen'] ?? 0)), $play !== '' ? 'var(--blue)' : ($on ? 'var(--ok)' : 'var(--sub)'))
            . $stat('Servidor', $srv !== '' ? h(host_of($srv)) : '—', $fs !== '' ? '📌 fijado por ti' : 'automático')
            . $stat('Calidad 24 h', $qg !== '' ? ucfirst($qg) : 'Sin datos', $q['plays'] ? $q['plays'] . ' repr. · ' . $q['stalls'] . ' cortes' : '', $gradeCol)
            . $stat('Caducidad', $expTxt, $acc && (int)$acc['max'] ? (int)$acc['max'] . ' pantalla' . ((int)$acc['max'] === 1 ? '' : 's') . ' contratada' . ((int)$acc['max'] === 1 ? '' : 's') : '', $expCol)
            . $stat('Velocidad', $spTxt, $sp ? ago((int)$sp['at']) : '')
            . '</div>';
        echo '<div class="tabs"><button class="tab on" data-t="res">Resumen</button><button class="tab" data-t="perf">Rendimiento</button>'
            . '<button class="tab" data-t="acc">Servidor y cuenta</button><button class="tab" data-t="ctl">Control</button></div>';

        // ── Resumen
        $wl = array_reverse($d['watchLog'] ?? []);
        $uOpts = '<option value="">— Sin usuario —</option>';
        foreach ($users as $uid => $u) $uOpts .= '<option value="' . h($uid) . '"' . ($uid === $owner ? ' selected' : '') . '>' . h($u['name']) . '</option>';
        echo '<div class="pane on" data-p="res"><div class="dgrid">'
            . '<div class="box"><h3>Identificación</h3>'
            . '<form method="post" action="' . h(link_for('owner', $id)) . '" class="frow"><label>Usuario</label><select name="owner" ' . $sel . '>' . $uOpts . '</select><button class="btn">Guardar</button></form>'
            . '<form method="post" action="' . h(link_for('label', $id)) . '" class="frow"><label>Nombre</label><input name="label" maxlength="50" value="' . h($label) . '" placeholder="Ej.: Tele del salón" style="font-family:inherit;font-size:14px"><button class="btn">Guardar</button></form>'
            . '<div class="kv" style="margin-top:10px"><span>Nombre del aparato</span><span>' . h($d['name'] ?? '—') . '</span>'
            . '<span>Tipo</span><span>' . h($kindTxt) . '</span><span>Versión de la app</span><span>' . h($d['ver'] ?? '?') . '</span>'
            . '<span>ID</span><span class="mono small muted">' . h($id) . '</span></div></div>'
            . '<div class="box"><h3>Conexión</h3><div class="kv">'
            . '<span>Ubicación</span><span>' . h(implode(', ', array_filter([$g['city'] ?? '', $g['regionName'] ?? '', $g['country'] ?? ''])) ?: '—') . '</span>'
            . '<span>Internet</span><span>' . h($g['isp'] ?? ($g['org'] ?? '—')) . (!empty($g['mobile']) ? ' · datos móviles' : '') . (!empty($g['hosting']) ? ' · <span style="color:var(--bad)">centro de datos</span>' : '') . '</span>'
            . '<span>IP</span><span class="mono">' . h($d['ip'] ?? '—') . '</span>'
            . '<span>Primera vez</span><span>' . date('d/m/Y H:i', (int)($d['first'] ?? 0)) . '</span>'
            . '<span>Última vez</span><span>' . date('d/m/Y H:i', (int)($d['seen'] ?? 0)) . ' · ' . ago((int)($d['seen'] ?? 0)) . '</span></div></div>'
            . '<div class="box"><h3>Actividad</h3>'
            . ($play !== '' ? '<p class="small" style="margin:0 0 10px;color:var(--blue)">▶ Viendo ahora: <b>' . h((string)($d['title'] ?? '')) . '</b> <span class="muted">(' . h($play) . ')</span></p>' : '')
            . ($wl ? '<ul class="hist">' . implode('', array_map(fn($e) => '<li><span class="muted">' . date('d/m H:i', (int)$e[0]) . ' · ' . h($e[1]) . '</span><br>' . h($e[2]) . '</li>', array_slice($wl, 0, 8))) . '</ul>'
                : '<p class="muted small" style="margin:0">Todavía no ha visto nada desde la última versión de la app.</p>')
            . '</div></div></div>';

        // ── Rendimiento
        $hist = $d['serverLog'] ?? [];
        echo '<div class="pane" data-p="perf"><div class="dgrid">'
            . '<div class="box"><h3>Calidad de imagen</h3><div class="kv">'
            . '<span>Últimas 24 h</span><span>' . h(q_text($q)) . ($qg ? ' · <b style="color:' . $gradeCol . '">' . $qg . '</b>' : '') . '</span>'
            . '<span>Última hora</span><span>' . h(q_text($q1)) . '</span>'
            . '<span>Último error</span><span>' . (!empty($d['lastErr']) ? h($d['lastErr'][1]) . ' · ' . ago((int)$d['lastErr'][0]) : '<span class="muted">Ninguno</span>') . '</span></div>'
            . '<p class="muted small" style="margin:10px 0 0">Arranque: lo que tarda en empezar a verse. Corte: cada vez que se para a cargar con el vídeo ya en marcha.</p></div>'
            . '<div class="box"><h3>Velocidad</h3><div class="kv">'
            . '<span>Descarga</span><span>' . ($sp ? ($sp['mbps'] === 'busy' ? 'No se hizo: estaba reproduciendo' : ($sp['mbps'] === 'err' ? 'Falló la prueba' : '<b>' . h($sp['mbps']) . ' Mbps</b>')) : '<span class="muted">Sin medir</span>') . '</span>'
            . '<span>Respuesta</span><span>' . ($sp && is_numeric($sp['mbps']) ? (int)$sp['ms'] . ' ms' : '—') . '</span>'
            . '<span>Medida</span><span>' . ($sp ? ago((int)$sp['at']) . (!empty($sp['server']) ? ' · ' . h(host_of($sp['server'])) : '') : '—') . '</span></div>'
            . ($spReq ? '<p class="small" style="color:var(--warn);margin:10px 0 0">⏳ Pedida ' . ago((int)$spReq['at']) . ': la hará en su próximo aviso si tiene la app abierta y no está reproduciendo.</p>' : '')
            . '<div style="margin-top:12px;display:flex;justify-content:space-between;align-items:center;gap:8px"><span class="muted small">HD ≈ 8 Mbps · 4K ≈ 25 Mbps</span><a class="btn" href="' . h(link_for('speed', $id)) . '">⚡ Probar velocidad</a></div></div>'
            . '<div class="box"><h3>Cambios de servidor</h3>'
            . ($hist ? '<ul class="hist">' . implode('', array_map(fn($e) => '<li><span class="muted">' . date('d/m H:i', (int)$e[0]) . '</span> · <span class="mono">' . h(host_of((string)$e[1])) . '</span> → <span class="mono">' . h(host_of((string)$e[2])) . '</span></li>', array_reverse($hist))) . '</ul>'
                : '<p class="muted small" style="margin:0">Sin cambios: siempre ha usado el mismo servidor.</p>')
            . '</div></div></div>';

        // ── Servidor y cuenta
        $sOpts = '<option value="">Automático (el recomendado' . (!empty($db['best']) ? ': ' . h(host_of($db['best'])) : '') . ')</option>';
        foreach ($servers as $i => $s) {
            $hh = $db['health'][$s] ?? null;
            $sOpts .= '<option value="' . h($s) . '"' . (strtolower($s) === $fs ? ' selected' : '') . '>' . ($i + 1) . '. ' . h(host_of($s)) . ($hh ? (!empty($hh['ok']) ? ' · funciona' : ' · no funciona') : '') . '</option>';
        }
        $o = $d['offer'] ?? null;
        $offerState = '';
        if ($o) $offerState = '<p class="small" style="color:var(--warn);margin:0 0 8px">⏳ Enviada (' . h($o['user']) . '), esperando que la actives en el aparato · <a class="muted" href="' . h(link_for('unassign', $id)) . '">retirar</a></p>';
        elseif (($d['offerResult'] ?? '') === 'ok') $offerState = '<p class="small" style="color:var(--ok);margin:0 0 8px">✓ Última cuenta enviada: activada el ' . date('d/m/Y H:i', (int)($d['offerAt'] ?? 0)) . '</p>';
        elseif (($d['offerResult'] ?? '') === 'no') $offerState = '<p class="small" style="color:var(--bad);margin:0 0 8px">✗ Última cuenta enviada: rechazada el ' . date('d/m/Y H:i', (int)($d['offerAt'] ?? 0)) . '</p>';
        echo '<div class="pane" data-p="acc"><div class="dgrid">'
            . '<div class="box"><h3>Servidor</h3><div class="kv">'
            . '<span>En uso</span><span class="mono">' . ($srv !== '' ? h($srv) : '—') . '</span>'
            . '<span>Desde</span><span>' . (!empty($d['serverAt']) ? date('d/m/Y H:i', (int)$d['serverAt']) : '—') . '</span>'
            . '<span>Modo</span><span>' . ($fs !== '' ? '<span style="color:var(--acc)">📌 Fijado a ' . h(host_of($fs)) . ($srv !== '' && strtolower($srv) !== $fs ? ' (cambiando…)' : '') . '</span>' : 'Automático') . '</span></div>'
            . '<form method="post" action="' . h(link_for('srvset', $id)) . '" class="frow" style="margin-top:12px"><select name="server" ' . $sel . '>' . $sOpts . '</select><button class="btn">Cambiar</button></form>'
            . '<p class="muted small" style="margin:8px 0 0">Fijado: se queda en ese aunque haya otro recomendado. Si deja de funcionar, la app se pasa sola a otro.</p></div>'
            . '<div class="box"><h3>Cuenta del proveedor</h3><div class="kv">'
            . '<span>Usuario</span><span class="mono">' . h($d['user'] ?? '—') . '</span>'
            . '<span>Estado</span><span>' . ($acc ? h($acc['st'] ?: '—') : '—') . '</span>'
            . '<span>Caducidad</span><span>' . ($acc ? acc_text(['exp' => $acc['exp'], 'max' => 0, 'act' => 0]) : '<span class="muted">Sin datos</span>') . '</span>'
            . (function () use ($acc, $devs, $d) {
                if (!$acc || !(int)$acc['max']) return '<span>Pantallas</span><span>—</span>';
                $nd = count(array_filter($devs, fn($x) => ($x['user'] ?? '') !== '' && ($x['user'] ?? '') === ($d['user'] ?? '')));
                $max = (int)$acc['max'];
                $act = (int)$acc['act'];
                return '<span>Conexiones a la vez</span><span style="color:' . ($act >= $max ? 'var(--bad)' : 'var(--tx)') . '"><b>' . $act . ' / ' . $max . '</b>' . ($act >= $max ? ' <span class="tag" style="background:var(--badbg);color:var(--bad)">al límite</span>' : '') . '</span>'
                    . '<span>Aparatos con la cuenta</span><span style="color:' . ($nd > $max ? 'var(--warn)' : 'var(--tx)') . '">' . $nd . '</span>';
            })()
            . '<span>Actualizado</span><span>' . ($acc ? ago((int)$acc['at']) : '—') . '</span></div></div>'
            . '<div class="box"><h3>Asignar otra cuenta</h3>' . $offerState
            . '<form method="post" action="' . h(link_for('assign', $id)) . '"><textarea name="link" rows="3" required placeholder="Pega el enlace del proveedor (M3U con username= y password=)"></textarea>'
            . '<div style="margin-top:8px;display:flex;justify-content:space-between;align-items:center;gap:8px"><span class="muted small">El aparato pedirá confirmación.</span><button class="btn pri">Asignar</button></div></form></div>'
            . '</div></div>';

        // ── Control
        $cfg = $d['cfg'] ?? ['buffer' => 'normal', 'live' => 'auto'];
        $opt = fn($v, $l, $cur) => '<option value="' . $v . '"' . ($v === $cur ? ' selected' : '') . '>' . $l . '</option>';
        echo '<div class="pane" data-p="ctl"><div class="dgrid">'
            . '<div class="box"><h3>Reproductor a distancia</h3><form method="post" action="' . h(link_for('cfg', $id)) . '">'
            . '<div class="frow"><label>Reserva de vídeo</label><select name="buffer" ' . $sel . '>' . $opt('normal', 'Normal (por defecto)', $cfg['buffer']) . $opt('grande', 'Grande (menos cortes)', $cfg['buffer']) . $opt('max', 'Máxima (internet flojo)', $cfg['buffer']) . '</select></div>'
            . '<div class="frow"><label>Formato del directo</label><select name="live" ' . $sel . '>' . $opt('auto', 'El que tenga elegido', $cfg['live']) . $opt('ts', 'TS (más estable)', $cfg['live']) . $opt('m3u8', 'HLS / m3u8', $cfg['live']) . '</select></div>'
            . '<div style="margin-top:10px;display:flex;justify-content:space-between;align-items:center;gap:8px"><span class="muted small">Si da tirones: «Grande» y «TS».</span><button class="btn pri">Enviar ajustes</button></div></form></div>'
            . '<div class="box"><h3>Mensaje en pantalla</h3><form method="post" action="' . h(link_for('msg')) . '"><input type="hidden" name="to" value="dev:' . h($id) . '">'
            . '<textarea name="text" rows="3" maxlength="400" placeholder="Le saldrá en la pantalla de este aparato" style="font-family:inherit;font-size:14px"></textarea>'
            . '<div style="margin-top:8px;display:flex;justify-content:space-between;align-items:center;gap:8px"><span class="muted small">Se marca como leído al cerrarlo.</span><button class="btn pri">Enviar</button></div></form></div>'
            . '<div class="box danger"><h3>Permisos</h3><p class="muted small" style="margin:0 0 10px">Estado actual: <b style="color:' . ($stCls === 'ok' ? 'var(--ok)' : ($stCls === 'bad' ? 'var(--bad)' : 'var(--warn)')) . '">' . $stTxt . '</b>' . (!empty($d['admin']) ? ' · desarrollador' : '') . '</p>'
            . '<div class="actions" style="margin:0">'
            . ($status !== 'allowed' ? '<a class="btn ok" href="' . h(link_for('allow', $id)) . '">✓ Permitir</a>' : '')
            . (empty($d['admin']) ? '<a class="btn" href="' . h(link_for('admin', $id)) . '">🛠 Hacer desarrollador</a>' : '<a class="btn" href="' . h(link_for('unadmin', $id)) . '">Quitar desarrollador</a>')
            . ($status !== 'blocked' ? '<a class="btn bad" href="' . h(link_for('block', $id)) . '" onclick="return confirm(\'¿Bloquear este aparato? Dejará de poder usar Noir+.\')">⛔ Bloquear</a>' : '')
            . '<a class="btn bad" href="' . h(link_for('forget', $id)) . '" onclick="return confirm(\'¿Quitarlo de la lista? Si vuelve a abrir la app, aparecerá como aparato nuevo esperando permiso.\')">🗑 Olvidar</a>'
            . '</div></div>'
            . '</div></div>';
        echo '</div></div>';
    }
    echo '<p class="muted small" style="margin-top:20px">«En uso» = la app está abierta en ese aparato (avisa cada 4 minutos). «Reproduciendo» dice qué está viendo (directo, película o serie, con su título). El servidor en uso y estos avisos llegan desde la última versión de cada app; los aparatos sin actualizar solo avisan al abrir la app.</p>';
    echo '</section>';
    echo '<script>
(function(){var f="all",q="";var devs=[].slice.call(document.querySelectorAll(".dev"));
function apply(){devs.forEach(function(d){var okF=f==="all"||(" "+d.dataset.f+" ").indexOf(" "+f+" ")>=0;var okQ=!q||d.dataset.s.indexOf(q)>=0;d.style.display=okF&&okQ?"":"none"});
document.querySelectorAll(".chip").forEach(function(c){c.classList.toggle("on",c.dataset.f===f)})}
document.getElementById("q").addEventListener("input",function(e){q=e.target.value.toLowerCase().trim();apply()});
document.querySelectorAll(".chip,.kpi[data-f],.ucard").forEach(function(c){c.addEventListener("click",function(){f=(f===c.dataset.f&&c.classList.contains("ucard"))?"all":c.dataset.f;apply();document.querySelectorAll(".ucard").forEach(function(u){u.classList.toggle("on",u.dataset.f===f)});if(c.classList.contains("ucard"))document.getElementById("q").scrollIntoView({behavior:"smooth"})})});
if(devs.length===1)devs[0].classList.add("open");
function showPg(n){document.querySelectorAll(".pgnav button").forEach(function(x){x.classList.toggle("on",x.dataset.pg===n)});document.querySelectorAll(".pg").forEach(function(x){x.classList.toggle("on",x.dataset.pg===n)});try{localStorage.setItem("noirPg",n)}catch(e){}}
document.querySelectorAll(".pgnav button").forEach(function(x){x.addEventListener("click",function(){showPg(x.dataset.pg)})});
document.querySelectorAll(".kpi[data-f],.ucard").forEach(function(x){x.addEventListener("click",function(){showPg("dev")})});
try{var lp=localStorage.getItem("noirPg");if(lp&&[].some.call(document.querySelectorAll(".pg"),function(x){return x.dataset.pg===lp}))showPg(lp)}catch(e){}
(function(){var b=document.getElementById("theme");function upd(){var l=document.documentElement.dataset.theme==="light";b.textContent=l?"🌙 Modo oscuro":"☀️ Modo claro"}upd();b.onclick=function(){var n=document.documentElement.dataset.theme==="light"?"dark":"light";document.documentElement.dataset.theme=n;try{localStorage.setItem("noirTheme",n)}catch(e){}upd()}})();
document.querySelectorAll(".det .tab").forEach(function(b){b.addEventListener("click",function(){var det=b.closest(".det");det.querySelectorAll(".tab").forEach(function(x){x.classList.toggle("on",x===b)});det.querySelectorAll(".pane").forEach(function(p){p.classList.toggle("on",p.dataset.p===b.dataset.t)})})});})();
</script></div></body></html>';
}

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
    if (!in_array($a, ['allow', 'block', 'list', 'admin', 'unadmin', 'assign', 'unassign', 'label', 'servers', 'forget', 'user_add', 'user_del', 'owner', 'check', 'probe', 'cfg', 'speed', 'msg', 'msgdel', 'srvset', 'ntfytest', 'cimport', 'ccheck', 'cdel', 'clients', 'cadd', 'lname', 'ldel', 'money', 'cstat'], true) || !hash_equals(sign("$a|$dev"), $_GET['k'] ?? '')) { http_response_code(403); exit('Enlace no válido'); }
    // La página de listas pregunta si ya terminó la comprobación para recargarse sola
    if ($a === 'cstat') {
        $d = json_decode(@file_get_contents($file) ?: '{}', true) ?: [];
        header('Content-Type: application/json'); header('Cache-Control: no-store');
        exit(json_encode(['at' => (int)($d['clientsAt'] ?? 0), 'run' => (int)($d['clientsRun'] ?? 0)]));
    }
    $msg = '';
    if ($a === 'cimport') {
        // Una línea por tele: nombre ⇥ MAC ⇥ aparato ⇥ Smart One (Lifetime / fecha / Expired) ⇥ servidor ⇥ usuario ⇥ contraseña
        $n = 0;
        $rows = [];
        foreach (preg_split('/\r?\n/', (string)($_POST['data'] ?? '')) as $line) {
            $f = array_map('trim', explode("\t", $line));
            if (count($f) < 7 || !preg_match('/^([0-9A-F]{2}:){5}[0-9A-F]{2}$/i', $f[1])) continue;
            $so = strtolower($f[3]) === 'lifetime' ? -1 : (strtolower($f[3]) === 'expired' ? 0 : (int)strtotime($f[3]));
            $srv = strtolower(rtrim($f[4], '/'));
            if ($srv !== '' && !preg_match('~^https?://~', $srv)) $srv = 'http://' . $srv;
            $rows[] = ['name' => mb_substr($f[0], 0, 60), 'mac' => strtoupper($f[1]), 'device' => mb_substr($f[2], 0, 40), 'soExp' => $so,
                'server' => $srv, 'user' => $f[5], 'pass' => $f[6]];
        }
        $n = with_db($file, function (&$db) use ($rows) {
            foreach ($rows as $r) {
                $cid = strtolower(str_replace(':', '', $r['mac']));
                $old = $db['clients'][$cid] ?? [];
                $db['clients'][$cid] = $r + $old + ['added' => time()];
            }
            if ($rows) log_event($db, '📥', 'Importados ' . count($rows) . ' clientes de Smart One');
            return count($rows);
        });
        if ($n) { @set_time_limit(180); check_clients($file); }
        $msg = $n ? '📥 Importados ' . $n . ' aparatos. He comprobado sus listas con el proveedor.' : '⚠️ No he encontrado ninguna línea válida. Pega la lista tal cual la copiaste de Smart One.';
    } elseif ($a === 'cadd') {
        // Añadir o editar un cliente a mano: app (Smart One, Buffon, Noir+, otra), nombre, aparato, MAC opcional, licencia de la app y, si quieres, su enlace del proveedor
        $app = in_array($_POST['app'] ?? '', ['smartone', 'buffon', 'noirplus', 'otra'], true) ? $_POST['app'] : 'otra';
        $mac = strtoupper(trim((string)($_POST['mac'] ?? '')));
        $soIn = strtolower(trim((string)($_POST['so'] ?? '')));
        $so = $soIn === '' || $soIn === 'lifetime' || $soIn === 'vida' ? -1 : ($soIn === 'caducada' || $soIn === 'expired' ? 0 : (int)strtotime(str_replace('/', '-', $soIn)));
        $linkIn = trim((string)($_POST['link'] ?? ''));
        $acc = $linkIn !== '' ? parse_provider($linkIn) : null;
        // Si no se pega enlace, se usan los campos sueltos (dirección, puerto, usuario y contraseña)
        $fSrv = trim((string)($_POST['srv'] ?? '')); $fPort = preg_replace('/\D/', '', (string)($_POST['port'] ?? ''));
        $fUser = trim((string)($_POST['user'] ?? '')); $fPass = trim((string)($_POST['pass'] ?? ''));
        if (!$acc && $fSrv !== '' && $fUser !== '') {
            if (!preg_match('~^https?://~i', $fSrv)) $fSrv = 'http://' . $fSrv;
            $fSrv = rtrim(preg_replace('~:\d+/?$~', '', $fSrv), '/');
            $acc = [$fSrv . ($fPort !== '' ? ':' . $fPort : ''), $fUser, $fPass];
        }
        $accChanged = false;
        $cidIn = preg_replace('/[^a-z0-9]/', '', strtolower((string)($_POST['cid'] ?? '')));
        $rnIn = trim((string)($_POST['renew'] ?? ''));
        $rn = $rnIn === '' ? 0 : (int)strtotime(str_replace('/', '-', $rnIn) . ' 23:59');
        $rnOk = ($_POST['renew_ok'] ?? '') === '1';
        if ($mac !== '' && !preg_match('/^([0-9A-F]{2}:){5}[0-9A-F]{2}$/', $mac)) $msg = '⚠️ La MAC no es válida (formato AA:BB:CC:DD:EE:FF) o déjala vacía.';
        elseif ($linkIn !== '' && !$acc) $msg = '⚠️ No he sabido leer el enlace del proveedor. Pega el M3U con username= y password=.';
        elseif (trim((string)($_POST['name'] ?? '')) === '') $msg = '⚠️ Pon quién lo usa o dónde está.';
        elseif ($rnIn !== '' && $rn <= 0) $msg = '⚠️ La fecha de renovación no es válida (dd/mm/aaaa).';
        else {
            $msg = with_db($file, function (&$db) use ($app, $mac, $so, $acc, $cidIn, $rn, $rnOk, &$accChanged) {
                $cid = $cidIn !== '' && isset($db['clients'][$cidIn]) ? $cidIn : ($mac !== '' ? strtolower(str_replace(':', '', $mac)) : 'c' . bin2hex(random_bytes(5)));
                $c = $db['clients'][$cid] ?? ['added' => time()];
                $c['app'] = $app;
                $c['mac'] = $mac;
                $c['name'] = mb_substr(trim(strip_tags((string)($_POST['name'] ?? ''))), 0, 60);
                $c['device'] = mb_substr(trim(strip_tags((string)($_POST['device'] ?? ''))), 0, 60);
                $c['soExp'] = $so;
                $c['notes'] = mb_substr(trim(strip_tags((string)($_POST['notes'] ?? ''))), 0, 200);
                $pr = str_replace(',', '.', trim((string)($_POST['price'] ?? '')));
                $c['price'] = $pr === '' ? '' : (string)round((float)$pr, 2);
                // La fecha de renovación solo cambia si la confirmaste dos veces
                $rnNote = '';
                if ($rn !== (int)($c['renew'] ?? 0)) {
                    if ($rnOk) { if ($rn) $c['renew'] = $rn; else unset($c['renew']); log_event($db, '📅', 'Renovación de ' . ($c['name'] ?? '') . ': ' . ($rn ? date('d/m/Y', $rn) : 'la del proveedor')); }
                    else $rnNote = ' ⚠️ La fecha de renovación no se ha cambiado porque no se confirmó.';
                }
                if ($acc && (strtolower($acc[0]) !== ($c['server'] ?? '') || $acc[1] !== ($c['user'] ?? '') || $acc[2] !== ($c['pass'] ?? ''))) {
                    $c['server'] = strtolower($acc[0]); $c['user'] = $acc[1]; $c['pass'] = $acc[2]; unset($c['acc'], $c['accErr'], $c['accWhy'], $c['gone']); $accChanged = true;
                }
                $db['clients'][$cid] = $c;
                log_event($db, '👤', 'Cliente guardado: ' . $c['name']);
                return '✅ «' . h($c['name']) . '» guardado.' . $rnNote;
            });
            if ($accChanged) { @set_time_limit(180); check_clients($file); }
        }
    } elseif ($a === 'ccheck') {
        @set_time_limit(180); check_clients($file);
        $msg = '🔎 Listas comprobadas ahora.';
    } elseif ($a === 'lname') {
        // Nombre de una lista (la misma cuenta del proveedor puesta en varios aparatos)
        $key = (string)($_POST['key'] ?? '');
        $nm = mb_substr(trim(strip_tags((string)($_POST['name'] ?? ''))), 0, 60);
        if (!preg_match('/^u:\S{1,80}$/u', $key)) $msg = '⚠️ Lista no válida.';
        else $msg = with_db($file, function (&$db) use ($key, $nm) {
            if ($nm === '') unset($db['lists'][$key]); else $db['lists'][$key]['name'] = $nm;
            return $nm === '' ? '✅ La lista vuelve a su nombre automático.' : '✅ Ahora el usuario de esta lista es «' . h($nm) . '».';
        });
    } elseif ($a === 'money') {
        $cost = (float)str_replace(',', '.', (string)($_POST['cost'] ?? '100'));
        $mine = (float)str_replace(',', '.', (string)($_POST['mine'] ?? '80'));
        $extra = (float)str_replace(',', '.', (string)($_POST['extra'] ?? '60'));
        $dev = max(1, min(10, (int)($_POST['dev'] ?? 1)));
        $msg = with_db($file, function (&$db) use ($cost, $mine, $extra, $dev) { $db['money'] = ['cost' => max(0, $cost), 'mine' => max(0, $mine), 'extra' => max(0, $extra), 'dev' => $dev]; return '✅ Importes guardados.'; });
    } elseif ($a === 'ldel') {
        // Quitar una lista entera: todos los aparatos guardados con esa cuenta del proveedor
        $key = (string)($_POST['key'] ?? '');
        if (!preg_match('/^u:\S{1,80}$/u', $key)) $msg = '⚠️ Lista no válida.';
        else $msg = with_db($file, function (&$db) use ($key) {
            $n = 0;
            foreach ($db['clients'] ?? [] as $cid => $c) if (!empty($c['user']) && 'u:' . strtolower($c['user']) === $key) { unset($db['clients'][$cid]); $n++; }
            unset($db['lists'][$key]);
            log_event($db, '🗑', 'Lista quitada (' . $n . ' aparatos)');
            return '🗑 Lista quitada (' . $n . ' aparatos).';
        });
    } elseif ($a === 'cdel') {
        $msg = with_db($file, function (&$db) use ($dev) {
            $n = $db['clients'][$dev]['name'] ?? '';
            unset($db['clients'][$dev]);
            return 'Cliente «' . h($n) . '» quitado del panel (no se toca nada en Smart One).';
        });
    } elseif ($a === 'ntfytest') {
        push_admin('Prueba de Noir+', 'Si ves esto, los avisos al móvil funcionan. 👍', [['Abrir el panel', link_for('list')]], 3, ['white_check_mark']);
        $msg = '📱 Aviso de prueba enviado. Si tienes ntfy suscrito al canal, te tiene que haber llegado.';
    } elseif ($a === 'srvset') {
        $want = strtolower(trim((string)($_POST['server'] ?? '')));
        $msg = with_db($file, function (&$db) use ($dev, $want) {
            if (!isset($db['devices'][$dev])) return 'Ese aparato ya no está en la lista.';
            $n = trim((string)($db['devices'][$dev]['label'] ?? '')) ?: ($db['devices'][$dev]['name'] ?? 'Aparato');
            if ($want === '' || !in_array($want, array_map('strtolower', $db['servers'] ?? []), true)) {
                unset($db['devices'][$dev]['forceServer']);
                log_event($db, '📌', $n . ': servidor en automático');
                return '«' . h($n) . '» vuelve a elegir servidor solo (el recomendado).';
            }
            $db['devices'][$dev]['forceServer'] = $want;
            log_event($db, '📌', $n . ': servidor fijado a ' . host_of($want));
            return '📌 «' . h($n) . '» se pasará a <b>' . h(host_of($want)) . '</b> en su próximo aviso (máx. 4 min con la app abierta, o al abrirla). Antes comprueba que su cuenta entra; si está viendo algo, espera a que termine.';
        });
    } elseif ($a === 'cfg') {
        $buf = in_array($_POST['buffer'] ?? '', ['normal', 'grande', 'max'], true) ? $_POST['buffer'] : 'normal';
        $live = in_array($_POST['live'] ?? '', ['auto', 'ts', 'm3u8'], true) ? $_POST['live'] : 'auto';
        $msg = with_db($file, function (&$db) use ($dev, $buf, $live) {
            if (!isset($db['devices'][$dev])) return 'Ese aparato ya no está en la lista.';
            if ($buf === 'normal' && $live === 'auto') unset($db['devices'][$dev]['cfg']); else $db['devices'][$dev]['cfg'] = ['buffer' => $buf, 'live' => $live];
            $n = trim((string)($db['devices'][$dev]['label'] ?? '')) ?: ($db['devices'][$dev]['name'] ?? 'Aparato');
            log_event($db, '⚙️', $n . ': reproductor → reserva ' . $buf . ', directo ' . $live);
            return '⚙️ Ajustes enviados a «' . h($n) . '». Se aplican en su próximo aviso (máx. 4 min) y en el siguiente vídeo que abra.';
        });
    } elseif ($a === 'speed') {
        $msg = with_db($file, function (&$db) use ($dev) {
            if (!isset($db['devices'][$dev])) return 'Ese aparato ya no está en la lista.';
            $db['devices'][$dev]['speedReq'] = ['id' => bin2hex(random_bytes(4)), 'at' => time()];
            return '⚡ Prueba de velocidad pedida. El aparato la hará en su próximo aviso (máx. 4 min, con la app abierta y sin estar reproduciendo). Recarga el panel en unos minutos.';
        });
    } elseif ($a === 'msg') {
        $text = mb_substr(trim(strip_tags((string)($_POST['text'] ?? ''))), 0, 400);
        $to = (string)($_POST['to'] ?? 'all');
        if (!preg_match('~^(all|user:[a-f0-9]+|dev:[a-zA-Z0-9-]+)$~', $to)) $to = 'all';
        $msg = $text === '' ? '⚠️ Escribe el mensaje.' : with_db($file, function (&$db) use ($text, $to) {
            $db['msgs'][] = ['id' => bin2hex(random_bytes(4)), 'text' => $text, 'to' => $to, 'at' => time(), 'reads' => []];
            $db['msgs'] = array_slice($db['msgs'], -30);
            log_event($db, '💬', 'Mensaje enviado (' . $to . '): ' . mb_substr($text, 0, 60));
            return '💬 Mensaje enviado. Le saldrá en pantalla en su próximo aviso (máx. 4 min con la app abierta, o al abrirla).';
        });
    } elseif ($a === 'msgdel') {
        $msg = with_db($file, function (&$db) use ($dev) {
            $db['msgs'] = array_values(array_filter($db['msgs'] ?? [], fn($m) => $m['id'] !== $dev));
            return 'Mensaje retirado.';
        });
    } elseif ($a === 'probe') {
        $raw = (string)($_POST['link'] ?? '');
        if (trim($raw) === '') {
            with_db($file, function (&$db) { unset($db['probe']); log_event($db, '🔑', 'Cuenta de prueba quitada'); });
            $msg = 'Cuenta de prueba quitada.';
        } elseif ($acc = parse_provider($raw)) {
            with_db($file, function (&$db) use ($acc) {
                $db['probe'] = ['user' => $acc[1], 'pass' => $acc[2]];
                $db['servers'] = $db['servers'] ?? [];
                if (!in_array(strtolower($acc[0]), $db['servers'], true)) $db['servers'][] = strtolower($acc[0]);
                log_event($db, '🔑', 'Cuenta de prueba guardada: ' . $acc[1]);
            });
            check_servers($file);
            $msg = '🔑 Cuenta de prueba guardada (' . h($acc[1]) . '). He comprobado todos los servidores con ella.';
        } else $msg = '⚠️ No he sabido sacar usuario y contraseña. Pega el enlace M3U del proveedor (con username= y password=).';
    } elseif ($a === 'check') {
        check_servers($file);
        $db2 = json_decode(@file_get_contents($file) ?: '{}', true) ?: [];
        $okN = count(array_filter($db2['health'] ?? [], fn($h) => !empty($h['ok'])));
        $msg = '🔎 Comprobados ' . count($db2['servers'] ?? []) . ' servidores: ' . $okN . ' funcionan.' . (!empty($db2['best']) ? ' Recomendado: <b>' . h(host_of($db2['best'])) . '</b>.' : ' ⚠️ Ninguno responde.');
    } elseif ($a === 'user_add') {
        $un = mb_substr(trim(strip_tags((string)($_POST['name'] ?? ''))), 0, 40);
        $note = mb_substr(trim(strip_tags((string)($_POST['note'] ?? ''))), 0, 120);
        $msg = $un === '' ? '⚠️ Ponle un nombre al usuario.' : with_db($file, function (&$db) use ($un, $note) {
            $db['users'][bin2hex(random_bytes(4))] = ['name' => $un, 'note' => $note, 'created' => time()];
            return '👤 Usuario «' . h($un) . '» creado. Ahora asígnale sus aparatos (en la ficha de cada aparato).';
        });
    } elseif ($a === 'user_del') {
        $msg = with_db($file, function (&$db) use ($dev) {
            if (!isset($db['users'][$dev])) return 'Ese usuario ya no existe.';
            $n = $db['users'][$dev]['name'];
            unset($db['users'][$dev]);
            foreach ($db['devices'] as &$d) if (($d['owner'] ?? '') === $dev) unset($d['owner']);
            unset($d);
            return 'Usuario «' . h($n) . '» borrado (sus aparatos quedan sin usuario, no se bloquean).';
        });
    } elseif ($a === 'owner') {
        $uid = (string)($_POST['owner'] ?? '');
        $msg = with_db($file, function (&$db) use ($dev, $uid) {
            if (!isset($db['devices'][$dev])) return 'Ese aparato ya no está en la lista.';
            $n = h(trim((string)($db['devices'][$dev]['label'] ?? '')) ?: ($db['devices'][$dev]['name'] ?? 'Aparato'));
            if ($uid === '' || !isset($db['users'][$uid])) { unset($db['devices'][$dev]['owner']); return '«' . $n . '» ya no tiene usuario.'; }
            $db['devices'][$dev]['owner'] = $uid;
            return '👤 «' . $n . '» ahora es de <b>' . h($db['users'][$uid]['name']) . '</b>.';
        });
    } elseif ($a === 'servers') {
        $srv = parse_servers((string)($_POST['servers'] ?? ''));
        with_db($file, function (&$db) use ($srv) { $db['servers'] = $srv; log_event($db, '🌐', 'Lista de servidores guardada (' . count($srv) . ')'); });
        check_servers($file);
        $msg = $srv ? '🌐 Guardados ' . count($srv) . ' servidor(es). Los aparatos los recibirán al abrir la app.' : 'Lista de servidores vaciada.';
    } elseif ($a !== 'list' && $a !== 'clients') {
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
            if ($a === 'forget') {
                unset($db['devices'][$dev]);
                return '🗑 «' . $n . '» quitado de la lista.';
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
            log_event($db, $a === 'allow' ? '✅' : '⛔', ($a === 'allow' ? 'Permitido: ' : 'Bloqueado: ') . html_entity_decode($n));
            return ($a === 'allow' ? '✅ Permitido: ' : '⛔ Bloqueado: ') . $n;
        });
    }
    // Tras una acción se vuelve a la lista (así recargar la página no repite la acción)
    if ($a !== 'list' && $a !== 'clients') {
        with_db($file, function (&$db) use ($msg) { $db['flash'] = ['m' => $msg, 't' => time()]; });
        header('Location: ' . link_for(in_array($a, ['cimport', 'ccheck', 'cdel', 'cadd', 'lname', 'ldel', 'money'], true) ? 'clients' : 'list'), true, 303);
        exit;
    }
    $flash = with_db($file, function (&$db) {
        $n = 0;
        foreach ($db['devices'] as &$d) if (empty($d['geo']) && !empty($d['ip']) && $n++ < 10) $d['geo'] = geo($d['ip']);
        unset($d);
        $f = $db['flash'] ?? null;
        unset($db['flash']);
        return ($f && time() - (int)$f['t'] < 60) ? (string)$f['m'] : '';
    });
    $db = json_decode(@file_get_contents($file) ?: '{}', true) ?: ['devices' => []];
    if ($a === 'clients') {
        // Cada vez que entras se comprueban las listas con el proveedor (como mucho una vez por minuto); la página se recarga sola al acabar
        $go = !empty($db['clients']) && with_db($file, function (&$db) {
            if (time() - (int)($db['clientsAt'] ?? 0) < 60 || time() - (int)($db['clientsRun'] ?? 0) < 180) return false;
            $db['clientsRun'] = time(); return true;
        });
        $running = $go || time() - (int)($db['clientsRun'] ?? 0) < 180;
        render_clients($db, $flash, $running);
        if ($go) {
            if (function_exists('fastcgi_finish_request')) fastcgi_finish_request();
            elseif (function_exists('litespeed_finish_request')) litespeed_finish_request();
            ignore_user_abort(true); @set_time_limit(180);
            check_clients($file);
            with_db($file, function (&$db) { unset($db['clientsRun']); });
        }
    } else render_panel($db, $flash);
    exit;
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
// Servidor que usa el aparato (solo la dirección, sin usuario ni contraseña)
$srvIn = trim(rawurldecode($_SERVER['HTTP_X_NOIR_SERVER'] ?? ''));
$playing = in_array($_SERVER['HTTP_X_NOIR_PLAYING'] ?? '', ['Directo', 'Película', 'Serie'], true) ? $_SERVER['HTTP_X_NOIR_PLAYING'] : '';
$titleIn = $playing === '' ? '' : mb_substr(trim(strip_tags(rawurldecode($_SERVER['HTTP_X_NOIR_TITLE'] ?? ''))), 0, 90);
$srvIn = preg_match('~^https?://[\w.-]+(:\d+)?$~i', $srvIn) ? strtolower($srvIn) : '';
$ip     = $_SERVER['REMOTE_ADDR'] ?? '';
// Calidad desde el último aviso: p=reproducciones;s=arranque medio ms;b=cortes;e=errores;x=último error
parse_str(str_replace(';', '&', (string)($_SERVER['HTTP_X_NOIR_QOS'] ?? '')), $qosIn);
// Cuenta del proveedor: exp=caducidad;max=conexiones;act=activas;st=estado
parse_str(str_replace(';', '&', (string)($_SERVER['HTTP_X_NOIR_ACCOUNT'] ?? '')), $accIn);
// Prueba de velocidad: id;megabits;ms
$speedIn = explode(';', (string)($_SERVER['HTTP_X_NOIR_SPEED'] ?? ''));

// El aparato ha leído un mensaje: ?msgack=id
if (isset($_GET['msgack'])) {
    $mid = (string)$_GET['msgack'];
    with_db($file, function (&$db) use ($dev, $mid) {
        foreach ($db['msgs'] ?? [] as $i => $m) if ($m['id'] === $mid) $db['msgs'][$i]['reads'][$dev] = time();
    });
    exit('{"ok":true}');
}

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
        log_event($db, $ok ? '🔑' : '✗', ($db['devices'][$dev]['name'] ?? 'Aparato') . ($ok ? ' activó la cuenta ' : ' rechazó la cuenta ') . $o['user']);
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

[$status, $isNew] = with_db($file, function (&$db) use ($dev, $name, $kind, $user, $ver, $legacy, $ip, $srvIn, $playing, $titleIn, $qosIn, $accIn, $speedIn) {
    $d = $db['devices'][$dev] ?? null;
    $isNew = $d === null;
    if ($isNew) { $d = ['status' => $legacy ? 'allowed' : 'pending', 'first' => time(), 'legacy' => $legacy]; log_event($db, '🆕', 'Aparato nuevo: ' . $name . ($legacy ? '' : ' (esperando permiso)')); }
    if (($d['ip'] ?? '') !== $ip || empty($d['geo'])) $d['geo'] = geo($ip);
    // Aparato nuevo desde fuera de España: bloqueado de entrada (luego puedes permitirlo desde el panel)
    if ($isNew && !$legacy && !empty($d['geo']['countryCode']) && $d['geo']['countryCode'] !== 'ES') {
        $d['status'] = 'blocked'; $d['autoBlocked'] = true; $d['changed'] = time();
        log_event($db, '🌍', 'Bloqueado solo por ser de fuera de España: ' . $name . ' (' . ($d['geo']['country'] ?? $d['geo']['countryCode']) . ')');
    }
    $d['name'] = $name; $d['kind'] = $kind; $d['ver'] = $ver; $d['ip'] = $ip; $d['seen'] = time();
    if ($user !== '') $d['user'] = $user;
    $d['playing'] = $playing;
    // Qué está viendo (y un pequeño historial de lo último visto)
    if ($titleIn !== '' && ($d['title'] ?? '') !== $titleIn) {
        $d['watchLog'][] = [time(), $playing, $titleIn];
        $d['watchLog'] = array_slice($d['watchLog'], -12);
    }
    $d['title'] = $titleIn;
    if ($srvIn !== '' && ($d['server'] ?? '') !== $srvIn) {
        if (!empty($d['server'])) {
            $d['serverLog'][] = [time(), $d['server'], $srvIn]; $d['serverLog'] = array_slice($d['serverLog'], -8);
            log_event($db, '🔀', (trim((string)($d['label'] ?? '')) ?: $name) . ' cambió de servidor: ' . host_of($d['server']) . ' → ' . host_of($srvIn));
        }
        $d['server'] = $srvIn; $d['serverAt'] = time();
    }
    // Calidad de reproducción: por aparato y por servidor (últimos 2 días)
    if (!empty($qosIn['p']) || !empty($qosIn['e'])) {
        $smp = [time(), (int)($qosIn['p'] ?? 0), (int)($qosIn['s'] ?? 0), (int)($qosIn['b'] ?? 0), (int)($qosIn['e'] ?? 0)];
        $keep = fn($a) => array_values(array_filter($a, fn($s) => (int)$s[0] > time() - 2 * 86400));
        $d['quality'] = array_slice($keep(array_merge($d['quality'] ?? [], [$smp])), -300);
        $sv = $d['server'] ?? '';
        if ($sv !== '') $db['quality'][$sv] = array_slice($keep(array_merge($db['quality'][$sv] ?? [], [$smp])), -600);
        if (!empty($qosIn['x'])) $d['lastErr'] = [time(), mb_substr((string)$qosIn['x'], 0, 40)];
        $who = trim((string)($d['label'] ?? '')) ?: $name;
        if ($smp[3] >= 5 || $smp[4] >= 3) {
            log_event($db, '📉', $who . ': ' . $smp[3] . ' cortes y ' . $smp[4] . ' errores en pocos minutos');
            alert_admin($db, 'q:' . $dev, 3600, '📉 Problemas de imagen en ' . $who,
                '<p><b>' . h($who) . '</b> ha tenido ' . $smp[3] . ' cortes y ' . $smp[4] . ' errores en los últimos minutos' . ($sv ? ' (servidor ' . h(host_of($sv)) . ')' : '') . '.</p>');
        }
    }
    // Cuenta: caducidad y conexiones
    if (!empty($accIn)) {
        $d['account'] = ['exp' => (int)($accIn['exp'] ?? 0), 'max' => (int)($accIn['max'] ?? 0), 'act' => (int)($accIn['act'] ?? 0),
            'st' => mb_substr((string)($accIn['st'] ?? ''), 0, 20), 'at' => time()];
        $exp = (int)($accIn['exp'] ?? 0);
        if ($exp > 0 && $exp - time() < 7 * 86400 && $exp > time() - 86400) {
            $days = max(0, (int)ceil(($exp - time()) / 86400));
            alert_admin($db, 'exp:' . ($user ?: $dev), 86400, '⏳ La cuenta ' . $user . ' caduca ' . ($days ? 'en ' . $days . ' días' : 'hoy'),
                '<p>La cuenta <b>' . h($user) . '</b> caduca el <b>' . date('d/m/Y', $exp) . '</b>. Renuévala para que no se corte.</p>');
        }
    }
    // Resultado de la prueba de velocidad pedida desde el panel
    if (count($speedIn) >= 3 && !empty($d['speedReq']) && hash_equals((string)$d['speedReq']['id'], $speedIn[0])) {
        $d['speed'] = ['mbps' => $speedIn[1], 'ms' => (int)$speedIn[2], 'at' => time(), 'server' => $d['server'] ?? ''];
        unset($d['speedReq']);
        log_event($db, '⚡', (trim((string)($d['label'] ?? '')) ?: $name) . ': prueba de velocidad ' . ($speedIn[1] === 'busy' ? 'no hecha (estaba reproduciendo)' : ($speedIn[1] === 'err' ? 'falló' : $speedIn[1] . ' Mbps, ' . (int)$speedIn[2] . ' ms')));
    }
    $db['devices'][$dev] = $d;
    return [$d['status'], $isNew];
});
$db = json_decode(@file_get_contents($file) ?: '{}', true) ?: ['devices' => []];
$isAdmin = !empty($db['devices'][$dev]['admin']);
$pending = $isAdmin ? count(array_filter($db['devices'], fn($x) => ($x['status'] ?? '') === 'pending')) : 0;

if ($isNew) {
    $d = json_decode(file_get_contents($file), true)['devices'][$dev];
    $place = implode(', ', array_filter([$d['geo']['city'] ?? '', $d['geo']['country'] ?? '']));
    $net = ($d['geo']['isp'] ?? '') . (!empty($d['geo']['hosting']) ? ' · centro de datos' : (!empty($d['geo']['mobile']) ? ' · datos móviles' : ''));
    if ($status === 'pending') push_admin('Aparato nuevo: ' . $name, "Pide permiso para usar Noir+.\n📍 " . ($place ?: 'ubicación desconocida') . ($net ? "\n🌐 " . $net : ''),
        [['✅ Permitir', link_for('allow', $dev)], ['⛔ Bloquear', link_for('block', $dev)]], 4, ['new']);
    elseif ($status === 'blocked') push_admin('Bloqueado (fuera de España): ' . $name, "Un aparato de fuera de España ha intentado entrar y se ha bloqueado solo.\n📍 " . ($place ?: '?') . ($net ? "\n🌐 " . $net : ''),
        [['✅ Permitir igualmente', link_for('allow', $dev)]], 3, ['no_entry']);
    if ($status === 'blocked') {
        mail_admin('Noir+ · Bloqueado (fuera de España): ' . $name,
            '<div style="font:15px sans-serif"><h2 style="font-weight:600">Aparato de fuera de España bloqueado</h2><p>Se ha bloqueado solo. Si es de confianza, permítelo.</p>' . device_card($dev, $d)
            . button(link_for('allow', $dev), 'Permitir igualmente', '#2e7d32') . '<p><a href="' . h(link_for('list')) . '">Ver todos los aparatos</a></p></div>');
    } elseif ($status === 'pending') {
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
$me = $db['devices'][$dev] ?? [];
// Mensaje sin leer para este aparato (a todos, a su usuario o solo a él), de los últimos 7 días
$msgOut = null;
if ($status === 'allowed') foreach (array_reverse($db['msgs'] ?? []) as $m) {
    if ((int)$m['at'] < time() - 7 * 86400 || isset($m['reads'][$dev])) continue;
    $tg = (string)$m['to'];
    if ($tg === 'all' || $tg === 'dev:' . $dev || ($tg === 'user:' . ($me['owner'] ?? '-'))) { $msgOut = ['id' => $m['id'], 'text' => $m['text']]; break; }
}
echo json_encode(['status' => $status, 'admin' => $isAdmin, 'pending' => $pending]
    + ($status === 'allowed' && !empty($db['servers']) ? ['servers' => array_values($db['servers'])] : [])
    + ($status === 'allowed' && !empty($me['forceServer']) ? ['preferred' => $me['forceServer'], 'pinned' => true]
        : ($status === 'allowed' && !empty($db['best']) ? ['preferred' => $db['best']] : []))
    + ($status === 'allowed' && !empty($me['cfg']) ? ['cfg' => $me['cfg']] : [])
    + ($status === 'allowed' && !empty($me['speedReq']) && time() - (int)$me['speedReq']['at'] < 1800 ? ['speed' => $me['speedReq']['id']] : [])
    + ($msgOut ? ['msg' => $msgOut] : [])
    + ($offer ? ['offer' => ['id' => $offer['id'], 'server' => $offer['server'], 'user' => $offer['user'], 'pass' => $offer['pass']]] : []),
    JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);

// Después de contestar a la app: cada 6 h se repasan las cuentas de los clientes de Smart One
if (!empty($db['clients']) && time() - (int)($db['clientsAt'] ?? 0) > 6 * 3600) {
    $goC = with_db($file, function (&$db) { if (time() - (int)($db['clientsAt'] ?? 0) <= 6 * 3600) return false; $db['clientsAt'] = time(); return true; });
    if ($goC) {
        if (function_exists('fastcgi_finish_request')) fastcgi_finish_request();
        elseif (function_exists('litespeed_finish_request')) litespeed_finish_request();
        ignore_user_abort(true); @set_time_limit(180);
        check_clients($file);
    }
}
// Después de contestar a la app: si hace más de 10 minutos que no se comprueban los servidores, se comprueban ahora
// (la app ya tiene su respuesta y no espera)
if (!empty($db['servers']) && time() - (int)($db['healthAt'] ?? 0) > 600) {
    $go = with_db($file, function (&$db) { if (time() - (int)($db['healthAt'] ?? 0) <= 600) return false; $db['healthAt'] = time(); return true; });
    if ($go) {
        if (function_exists('fastcgi_finish_request')) fastcgi_finish_request();
        elseif (function_exists('litespeed_finish_request')) litespeed_finish_request();
        ignore_user_abort(true);
        @set_time_limit(90);
        check_servers($file);
    }
}
