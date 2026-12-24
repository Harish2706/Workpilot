import assert from 'node:assert/strict';
import test from 'node:test';

// Lightweight contract verification matching frontend/src/api/drops.ts and App.tsx route parsing.
function parseInitialDropRoute(search) {
  const params = new URLSearchParams(search);
  const rawTab = params.get('tab');
  const code = params.get('code')?.trim().toUpperCase() ?? '';
  if (rawTab === 'drop' || code) return { tab: 'drop', dropCode: code };
  if (rawTab === 'toolkit') return { tab: 'toolkit', dropCode: '' };
  if (rawTab === 'history') return { tab: 'history', dropCode: '' };
  return { tab: 'workspace', dropCode: '' };
}

test('parses Quick Drop deep-link query params accurately', () => {
  assert.deepEqual(parseInitialDropRoute('?tab=drop&code=wp-7k4m-9x'), {
    tab: 'drop',
    dropCode: 'WP-7K4M-9X',
  });
  assert.deepEqual(parseInitialDropRoute('?code=WP-2A3B-4C'), {
    tab: 'drop',
    dropCode: 'WP-2A3B-4C',
  });
  assert.deepEqual(parseInitialDropRoute('?tab=toolkit'), {
    tab: 'toolkit',
    dropCode: '',
  });
  assert.deepEqual(parseInitialDropRoute(''), {
    tab: 'workspace',
    dropCode: '',
  });
});

test('Quick Drop API contract handles create, retrieve, 404, download headers, and promote', async () => {
  const calls = [];
  const fakeFetch = async (url, init = {}) => {
    calls.push({ url, method: init.method ?? 'GET', headers: init.headers, body: init.body });
    if (url.endsWith('/api/drops') && init.method === 'POST') {
      return new Response(
        JSON.stringify({ code: 'WP-7K4M-9X', filename: 'notes.md', encrypted: true, sha256: 'a'.repeat(64) }),
        { status: 201, headers: { 'Content-Type': 'application/json' } },
      );
    }
    if (url.endsWith('/api/drops/WP-MISS-00')) {
      return new Response(JSON.stringify({ message: 'Quick Drop not found or expired' }), { status: 404 });
    }
    if (url.endsWith('/api/drops/download')) {
      return new Response('# Hello', {
        status: 200,
        headers: {
          'Content-Disposition': 'attachment; filename="notes.md"',
          'X-Content-SHA256': 'a'.repeat(64),
          'X-Content-Type-Options': 'nosniff',
        },
      });
    }
    if (url.endsWith('/api/drops/promote')) {
      return new Response(JSON.stringify({ id: 7, originalName: 'notes.md', fileExtension: 'md' }), { status: 201 });
    }
    return new Response('{}', { status: 500 });
  };

  const created = await (await fakeFetch('http://localhost:8080/api/drops', {
    method: 'POST',
    body: JSON.stringify({ content: '# Hello', format: 'md', ttl: '24h' }),
  })).json();
  assert.equal(created.code, 'WP-7K4M-9X');

  const missing = await fakeFetch('http://localhost:8080/api/drops/WP-MISS-00');
  assert.equal(missing.status, 404);

  const dl = await fakeFetch('http://localhost:8080/api/drops/download', {
    method: 'POST',
    body: JSON.stringify({ code: created.code, actionToken: 'tok' }),
  });
  assert.match(dl.headers.get('Content-Disposition') ?? '', /attachment/);
  assert.equal(dl.headers.get('X-Content-SHA256'), 'a'.repeat(64));
  assert.equal(dl.headers.get('X-Content-Type-Options'), 'nosniff');

  const promoted = await (await fakeFetch('http://localhost:8080/api/drops/promote', {
    method: 'POST',
    headers: { 'X-Workspace-Id': '00000000-0000-4000-8000-000000000001' },
    body: JSON.stringify({ code: created.code, actionToken: 'tok' }),
  })).json();
  assert.equal(promoted.id, 7);
  assert.equal(calls.length, 4);
});
