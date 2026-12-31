<?php
/**
 * Noir+ · descargas desde tu web (jonatanmontero.es/noir/dl.php).
 *
 * La app ya no descarga nada de GitHub: pide aquí las actualizaciones (Android y Windows) y los catálogos
 * (guía, próximos estrenos, plataformas). Este archivo los coge de GitHub, los guarda en data/dl/ y los sirve.
 * Así el repositorio puede ser privado: basta con poner GH_TOKEN (solo lectura) en config.php.
 *
 *   dl.php?f=android/latest.json         → {"tag":"v2.0.173","code":173}
 *   dl.php?f=android/NoirPlus.apk        (también .sha256 y changelog.json)
 *   dl.php?f=windows/windows-version.txt (también NoirPlus-Setup.exe, .sha256 y changelog-windows.json)
 *   dl.php?f=catalog/epg.tsv.gz          (cualquier archivo de la versión «catalog»)
 */
declare(strict_types=1);
@include __DIR__ . '/config.php';
// El permiso de lectura de GitHub va en su propio archivo (gh_token.php, cerrado al público): <?php define('GH_TOKEN', 'github_pat_…');
@include __DIR__ . '/gh_token.php';

const REPO = 'jonatanmonteror-gif/noir-plus';
$dir = __DIR__ . '/data/dl';
@mkdir($dir, 0775, true);

function fail(int $code, string $msg): void { http_response_code($code); header('Content-Type: text/plain; charset=utf-8'); exit($msg); }

/**
 * Llamada a GitHub con GH_TOKEN, si está puesto (necesario cuando el repositorio es privado). Si con él falla (p. ej. ha
 * caducado, y GitHub lo rechaza aunque el repositorio sea público), se prueba sin él.
 */
function gh(string $url, bool $raw = false, ?string $saveTo = null): ?string {
    $has = defined('GH_TOKEN') && GH_TOKEN !== '';
    $r = gh_call($url, $raw, $saveTo, $has);
    return $r === null && $has ? gh_call($url, $raw, $saveTo, false) : $r;
}
function gh_call(string $url, bool $raw, ?string $saveTo, bool $token): ?string {
    $h = ['User-Agent: NoirPlus-Server', 'Accept: ' . ($raw ? 'application/octet-stream' : 'application/vnd.github+json'), 'X-GitHub-Api-Version: 2022-11-28'];
    if ($token) $h[] = 'Authorization: Bearer ' . GH_TOKEN;
    $ch = curl_init($url);
    $fp = null;
    curl_setopt_array($ch, [CURLOPT_HTTPHEADER => $h, CURLOPT_FOLLOWLOCATION => true, CURLOPT_CONNECTTIMEOUT => 10, CURLOPT_TIMEOUT => $saveTo ? 600 : 20, CURLOPT_FAILONERROR => true]);
    if ($saveTo) { $fp = fopen($saveTo, 'wb'); curl_setopt($ch, CURLOPT_FILE, $fp); } else curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
    $out = curl_exec($ch);
    $ok = $out !== false && curl_getinfo($ch, CURLINFO_RESPONSE_CODE) < 400;
    curl_close($ch);
    if ($fp) fclose($fp);
    return $ok ? ($saveTo ? '' : (string)$out) : null;
}

/** Datos de una versión de GitHub (latest, windows o catalog), guardados 5 minutos. */
function release(string $dir, string $tag): ?array {
    $cache = $dir . '/rel-' . $tag . '.json';
    if (is_file($cache) && time() - filemtime($cache) < 300) return json_decode((string)file_get_contents($cache), true);
    $url = 'https://api.github.com/repos/' . REPO . '/releases/' . ($tag === 'latest' ? 'latest' : 'tags/' . $tag);
    $j = gh($url);
    $r = $j ? json_decode($j, true) : null;
    if (!is_array($r) || empty($r['tag_name'])) {
        // GitHub no contesta: se sigue usando lo último que se supo
        if (is_file($cache)) { touch($cache, time() - 240); return json_decode((string)file_get_contents($cache), true); }
        return null;
    }
    $keep = ['tag' => $r['tag_name'], 'name' => $r['name'] ?? '', 'assets' => []];
    foreach ($r['assets'] ?? [] as $a) $keep['assets'][$a['name']] = ['id' => $a['id'], 'size' => $a['size'], 'at' => $a['updated_at']];
    file_put_contents($cache . '.tmp', json_encode($keep));
    rename($cache . '.tmp', $cache);
    return $keep;
}

$f = (string)($_GET['f'] ?? '');
if (!preg_match('~^(android|windows|catalog)/([A-Za-z0-9._-]{1,80})$~', $f, $m)) fail(404, 'No existe');
[, $where, $name] = $m;
$tag = ['android' => 'latest', 'windows' => 'windows', 'catalog' => 'catalog'][$where];
$rel = release($dir, $tag);
if (!$rel) fail(503, 'Las descargas no están disponibles ahora mismo. Prueba en un rato.');

// Versión de Android publicada (la app la consulta para saber si hay actualización)
if ($where === 'android' && $name === 'latest.json') {
    header('Content-Type: application/json'); header('Cache-Control: no-store');
    exit(json_encode(['tag' => $rel['tag'], 'code' => (int)substr(strrchr($rel['tag'], '.') ?: '.0', 1), 'name' => $rel['name']]));
}
$a = $rel['assets'][$name] ?? null;
if (!$a) fail(404, 'No existe');

// Cada archivo se baja de GitHub una sola vez por versión y luego se sirve desde aquí
$file = $dir . '/' . $where . '-' . $a['id'] . '-' . preg_replace('/\W/', '', $a['at']) . '-' . $name;
if (!is_file($file) || filesize($file) !== (int)$a['size']) {
    @set_time_limit(900);
    $lock = fopen($dir . '/' . $where . '-' . $name . '.lock', 'c');
    flock($lock, LOCK_EX);
    if (!is_file($file) || filesize($file) !== (int)$a['size']) {
        $tmp = $file . '.part';
        if (gh('https://api.github.com/repos/' . REPO . '/releases/assets/' . $a['id'], true, $tmp) === null || filesize($tmp) !== (int)$a['size']) {
            @unlink($tmp);
            flock($lock, LOCK_UN);
            fail(503, 'No se pudo preparar la descarga. Prueba en un rato.');
        }
        rename($tmp, $file);
        // Se borran las copias viejas de este mismo archivo
        foreach (glob($dir . '/' . $where . '-*-' . $name) ?: [] as $old) if ($old !== $file) @unlink($old);
    }
    flock($lock, LOCK_UN);
}

$types = ['apk' => 'application/vnd.android.package-archive', 'exe' => 'application/octet-stream', 'json' => 'application/json', 'txt' => 'text/plain', 'sha256' => 'text/plain', 'gz' => 'application/gzip', 'tsv' => 'text/tab-separated-values'];
$ext = strtolower(pathinfo($name, PATHINFO_EXTENSION));
header('Content-Type: ' . ($types[$ext] ?? 'application/octet-stream'));
header('Content-Length: ' . filesize($file));
$small = in_array($name, ['latest.json', 'windows-version.txt', 'changelog.json', 'changelog-windows.json'], true) || str_ends_with($name, '.sha256');
header('Cache-Control: ' . (in_array($ext, ['apk', 'exe'], true) ? 'no-cache' : ($small ? 'no-cache, max-age=30' : 'max-age=300')));
if (in_array($ext, ['apk', 'exe'], true)) header('Content-Disposition: attachment; filename="' . $name . '"');
while (ob_get_level()) ob_end_clean();
readfile($file);
