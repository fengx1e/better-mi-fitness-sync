const adminPath = '/manage/sync';

function formatTsShanghai(ms) {
  return ms ? shanghaiDateTimeFromMs(ms) + ' (UTC+8)' : '尚未同步';
}

function adminPage({ state, key, revoked = false }) {
  const configured = Boolean(state?.configured);
  const statusBadge = configured ? '已启用上传密钥' : '尚未启用上传密钥';
  const issued = key
    ? '<section class="box"><h2>新的上传密钥（仅显示一次）</h2>' +
      '<p>请将密钥复制到健康中枢和「来硬的」各自的「上传密钥」栏。</p>' +
      '<input type="text" spellcheck="false" autocomplete="off" readonly value="' + key + '"></section>'
    : '';
  const statsHtml = '<section class="box"><h2>当前同步状态</h2><ul>' +
    '<li><strong>小米健康数据</strong>：' + (state?.healthDays ?? 0) + ' 天 · 最近接收：' + formatTsShanghai(state?.healthReceivedAt) + '</li>' +
    '<li><strong>「来硬的」训练备份</strong>：' + (state?.gangjiWorkouts ?? 0) + ' 次训练 · 最近接收：' + formatTsShanghai(state?.gangjiReceivedAt) + '</li>' +
    '</ul></section>';

  return html(
    '<main><h1>个人运动健康数据中心 · 同步管理</h1>' +
    '<p>密钥状态：<strong>' + statusBadge + '</strong></p>' +
    (revoked ? '<p>上传密钥已作废，已有数据快照仍可在 ChatGPT 中查询。</p>' : '') +
    issued +
    statsHtml +
    '<form method="post">' +
    '<button name="action" value="rotate">' + (configured ? '更换上传密钥' : '生成上传密钥') + '</button>' +
    (configured ? ' <button name="action" value="revoke">作废上传密钥</button>' : '') +
    '</form>' +
    '<p class="muted">接口路径：小米健康上传 <code>PUT /hub/v1/health</code> · 「来硬的」训练上传 <code>PUT /laiyingde/v1/backup</code> · 导出健康数据 <code>GET /hub/v1/health/export</code>。</p>' +
    '<p class="muted">手机端同步需同时携带 Sites 网关令牌（<code>OAI-Sites-Authorization</code>）与此处生成的上传密钥（<code>Authorization: Bearer ...</code>）。</p>' +
    '</main>',
    '个人运动健康数据中心 · 同步管理',
  );
}

function sameOrigin(request) {
  const origin = request.headers.get('Origin');
  if (origin && origin !== 'null') {
    return origin === new URL(request.url).origin || request.headers.get('Sec-Fetch-Site') === 'same-origin';
  }
  return request.headers.get('Sec-Fetch-Site') === 'same-origin';
}

async function handleAdmin(request, db) {
  try {
    const ownerHash = await ownerAccess(db, request);
    if (!ownerHash) return new Response(null, { status: 401, headers });
    if (request.method === 'GET') {
      const state = await getHubStatusForOwner(db);
      return adminPage({ state });
    }
    if (request.method !== 'POST') {
      return new Response(null, { status: 405, headers: { ...headers, Allow: 'GET, POST' } });
    }
    if (!sameOrigin(request)) return new Response(null, { status: 403, headers });
    let rawBytes;
    try {
      rawBytes = await readStreamBytes(request.body, 2048);
    } catch {
      return new Response(null, { status: 400, headers });
    }
    const form = new URLSearchParams(new TextDecoder().decode(rawBytes));
    switch (form.get('action')) {
      case 'rotate': {
        const key = await rotateKey(db, ownerHash);
        const state = await getHubStatusForOwner(db);
        return key ? adminPage({ state, key }) : new Response(null, { status: 403, headers });
      }
      case 'revoke': {
        await revokeKey(db, ownerHash);
        const state = await getHubStatusForOwner(db);
        return adminPage({ state, revoked: true });
      }
      default:
        return new Response(null, { status: 400, headers });
    }
  } catch {
    return new Response('同步管理页暂不可用，请稍后重试。', { status: 503, headers });
  }
}
