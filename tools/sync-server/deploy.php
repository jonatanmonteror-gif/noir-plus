<?php
/**
 * Noir+ · actualizar los archivos del servidor desde GitHub (aunque el repositorio sea privado).
 * POST deploy.php?k=<firma>  con  sha=<commit>  y  files=gate.php,dl.php,…
 * La firma es la misma que usa el panel (HMAC con SECRET de config.php); el enlace sale escondido en el panel.
 * Usa GH_TOKEN (gh_token.php) para leer el repositorio.
 */
declare(strict_types=1);
require __DIR__ . '/config.php';
@include __DIR__ . '/gh_token.php';
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');

const REPO = 'jonatanmonteror-gif/noir-plus';
const ALLOWED = ['gate.php', 'dl.php', 'index.php', 'sync.php', 'deploy.php', '.htaccess'];

function out(int $code, array $j): void { http_response_code($code); exit(json_encode($j, JSON_UNESCAPED_UNICODE)); }

$k = (string)($_GET['k'] ?? '');
if (!hash_equals(substr(hash_hmac('sha256', 'deploy|', SECRET), 0, 32), $k)) out(403, ['ok' => false, 'error' => 'Firma no válida']);
if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'POST') out(405, ['ok' => false, 'error' => 'Solo POST']);
$sha = (string)($_POST['sha'] ?? '');
if (!preg_match('/^[0-9a-f]{40}$/', $sha)) out(400, ['ok' => false, 'error' => 'Commit no válido']);
$files = array_values(array_filter(array_map('trim', explode(',', (string)($_POST['files'] ?? '')))));
if (!$files || array_diff($files, ALLOWED)) out(400, ['ok' => false, 'error' => 'Archivos no permitidos']);

$res = [];
foreach ($files as $f) {
    $h = ['User-Agent: NoirPlus-Server', 'Accept: application/vnd.github.raw', 'X-GitHub-Api-Version: 2022-11-28'];
    if (defined('GH_TOKEN') && GH_TOKEN !== '') $h[] = 'Authorization: Bearer ' . GH_TOKEN;
    $ch = curl_init('https://api.github.com/repos/' . REPO . '/contents/tools/sync-server/' . rawurlencode($f) . '?ref=' . $sha);
    curl_setopt_array($ch, [CURLOPT_HTTPHEADER => $h, CURLOPT_RETURNTRANSFER => true, CURLOPT_FOLLOWLOCATION => true, CURLOPT_TIMEOUT => 30]);
    $body = curl_exec($ch);
    $code = (int)curl_getinfo($ch, CURLINFO_RESPONSE_CODE);
    curl_close($ch);
    if ($body === false || $code !== 200 || $body === '') { $res[$f] = 'error ' . $code; continue; }
    if (str_ends_with($f, '.php') && strncmp($body, '<?php', 5) !== 0) { $res[$f] = 'no parece PHP'; continue; }
    $dst = __DIR__ . '/' . $f;
    if (is_file($dst) && $f !== 'deploy.php') @copy($dst, $dst . '.prev');
    $tmp = $dst . '.new';
    if (file_put_contents($tmp, $body) !== strlen($body) || !rename($tmp, $dst)) { @unlink($tmp); $res[$f] = 'no se pudo escribir'; continue; }
    $res[$f] = strlen($body);
}
if (function_exists('opcache_reset')) @opcache_reset();
out(200, ['ok' => !array_filter($res, 'is_string'), 'files' => $res]);
