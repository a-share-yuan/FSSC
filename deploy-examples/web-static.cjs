/* FSSC 部署机前端托管件：静态 dist + /api 反代（零 npm 依赖，仅需 Node 18+）
   用法：node web-static.cjs [dist目录] [端口] [后端地址] */
const http = require('http');
const fs = require('fs');
const path = require('path');

const DIST = path.resolve(process.argv[2] || 'frontend/dist');
const PORT = Number(process.argv[3] || process.env.FSSC_WEB_PORT || 8080);
const BACKEND = (process.argv[4] || process.env.FSSC_API_TARGET || 'http://127.0.0.1:8089').replace(/\/+$/, '');
const bUrl = new URL(BACKEND);

const MIME = {
  '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8', '.svg': 'image/svg+xml',
  '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg',
  '.gif': 'image/gif', '.webp': 'image/webp', '.ico': 'image/x-icon',
  '.woff': 'font/woff', '.woff2': 'font/woff2', '.ttf': 'font/ttf',
  '.map': 'application/json; charset=utf-8', '.txt': 'text/plain; charset=utf-8'
};

function reply(res, code, body, type) {
  res.writeHead(code, { 'Content-Type': type || 'text/plain; charset=utf-8' });
  res.end(body);
}

function serveStatic(req, res, urlPath) {
  let p = decodeURIComponent(urlPath.split('?')[0]);
  if (p === '/' || p === '') p = '/index.html';
  const abs = path.join(DIST, path.normalize(p).replace(/^(\.\.[\\/])+/, ''));
  if (abs !== DIST && !abs.startsWith(DIST + path.sep)) return reply(res, 403, 'forbidden');
  fs.stat(abs, function (err, st) {
    if (!err && st.isDirectory()) return pipeFile(req, res, path.join(abs, 'index.html'));
    if (!err) return pipeFile(req, res, abs);
    // SPA history 模式回退到 index.html
    fs.stat(path.join(DIST, 'index.html'), function (e2, s2) {
      if (e2 || !s2.isFile()) return reply(res, 404, 'not found: ' + p);
      pipeFile(req, res, path.join(DIST, 'index.html'));
    });
  });
}

function pipeFile(req, res, abs) {
  fs.stat(abs, function (err, st) {
    if (err || !st.isFile()) return reply(res, 404, 'not found');
    res.writeHead(200, {
      'Content-Type': MIME[path.extname(abs).toLowerCase()] || 'application/octet-stream',
      'Content-Length': st.size
    });
    const s = fs.createReadStream(abs);
    s.on('error', function () { res.destroy(); });
    s.pipe(res);
  });
}

function proxy(req, res) {
  const chunks = [];
  req.on('data', function (c) { chunks.push(c); });
  req.on('end', function () {
    const body = Buffer.concat(chunks);
    const headers = Object.assign({}, req.headers);
    // keep the original Host header on purpose: the backend's originGuardFilter compares
    // Origin/Referer host against req.getServerName(); stripping Host makes every LAN IP
    // look cross-site and writes get 403 (rendered as 'no permission' in the UI).
    delete headers['connection'];
    const up = http.request(
      { hostname: bUrl.hostname, port: bUrl.port || 80, path: req.url, method: req.method, headers: headers },
      function (pr) {
        res.writeHead(pr.statusCode || 502, pr.headers);
        pr.pipe(res);
      }
    );
    up.on('error', function (e) {
      reply(res, 502, JSON.stringify({
        code: 502,
        msg: '后端未启动或不可达：' + BACKEND + '（' + e.message + '）。请先运行 启动后端.bat'
      }), 'application/json; charset=utf-8');
    });
    if (body.length) up.write(body);
    up.end();
  });
}

const server = http.createServer(function (req, res) {
  if (req.url.indexOf('/api') === 0) return proxy(req, res);
  if (req.url === '/__web_static_health') return reply(res, 200, 'ok');
  serveStatic(req, res, req.url);
});

server.listen(PORT, function () {
  console.log('[fssc-web-static] dist=' + DIST);
  console.log('[fssc-web-static] http://localhost:' + PORT + '  /api -> ' + BACKEND);
});
server.on('error', function (e) {
  console.error('[fssc-web-static] 启动失败：' + e.message);
  process.exit(1);
});
