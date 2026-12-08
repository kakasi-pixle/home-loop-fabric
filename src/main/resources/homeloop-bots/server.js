'use strict';

const http = require('node:http');
const mineflayer = require('mineflayer');

const TOKEN = process.argv[2];
const PORT = Number(process.argv[3]);
const VERSION = '1.21.11';
const HOME_COMMAND = 'home';
const MENU_CLOSE_DELAY_MS = 500;
const HOME_REPEAT_DELAY_MS = 7000;

const ACCOUNT_NAMES = [
  'THEnniihhak',
  'JJUIDkddn',
  'ksadiuUU',
  'mmanhhfu',
  'IAMdhhaoo'
];

const accounts = new Map(ACCOUNT_NAMES.map(username => [
  username,
  {
    username,
    bot: null,
    state: 'Disconnected',
    detail: '',
    looping: false,
    loopTask: null,
    generation: 0
  }
]));

const delay = ms => new Promise(resolve => setTimeout(resolve, ms));

function safeText(value) {
  if (typeof value === 'string') return value;
  try { return JSON.stringify(value); } catch { return String(value); }
}

function publicState() {
  const result = {};
  for (const [username, entry] of accounts) {
    result[username] = {
      state: entry.state,
      detail: entry.detail,
      looping: entry.looping
    };
  }
  return { ok: true, accounts: result };
}

function getAccount(username) {
  return accounts.get(username);
}

function validateServer(body) {
  const host = typeof body.host === 'string' ? body.host.trim() : '';
  const port = Number(body.port);
  if (!host || host.length > 255 || !Number.isInteger(port) || port < 1 || port > 65535) {
    throw new Error('Enter a valid server host and port.');
  }
  return { host, port };
}

function connectAccount(username, host, port) {
  const entry = getAccount(username);
  if (!entry) throw new Error('Unknown account name.');
  if (entry.bot && entry.state !== 'Disconnected' && entry.state !== 'Error') {
    throw new Error(username + ' is already connecting or connected.');
  }

  entry.generation++;
  entry.looping = false;
  entry.loopTask = null;
  entry.detail = 'Connecting to ' + host + ':' + port;
  entry.state = 'Connecting';

  let bot;
  try {
    bot = mineflayer.createBot({
      host,
      port,
      username,
      auth: 'offline',
      version: VERSION,
      hideErrors: false
    });
  } catch (error) {
    entry.state = 'Error';
    entry.detail = safeText(error);
    entry.bot = null;
    throw error;
  }

  entry.bot = bot;
  const generation = entry.generation;

  bot.once('login', () => {
    if (entry.generation !== generation) return;
    entry.state = 'Connected';
    entry.detail = 'Logged in';
  });

  bot.once('spawn', () => {
    if (entry.generation !== generation) return;
    entry.state = 'Online';
    entry.detail = 'In world';
  });

  bot.on('windowOpen', () => {
    if (entry.generation === generation && entry.looping) {
      entry.detail = 'Menu opened; looking for a bed';
    }
  });

  bot.on('kicked', reason => {
    if (entry.generation !== generation) return;
    entry.state = 'Kicked';
    entry.detail = safeText(reason).slice(0, 120);
    entry.looping = false;
  });

  bot.on('error', error => {
    if (entry.generation !== generation) return;
    entry.state = 'Error';
    entry.detail = safeText(error).slice(0, 120);
    entry.looping = false;
  });

  bot.on('end', () => {
    if (entry.generation !== generation) return;
    entry.state = 'Disconnected';
    entry.detail = 'Connection closed';
    entry.looping = false;
    entry.bot = null;
  });
}

function disconnectAccount(username) {
  const entry = getAccount(username);
  if (!entry) throw new Error('Unknown account name.');

  entry.looping = false;
  entry.generation++;
  const bot = entry.bot;
  entry.bot = null;
  entry.state = 'Disconnected';
  entry.detail = 'Disconnected by user';

  if (bot) {
    try { bot.quit('Disconnected from Home Loop manager'); } catch {}
  }
}

function findBedSlot(window) {
  if (!window || !Array.isArray(window.slots)) return -1;

  const inventoryStart = Number.isInteger(window.inventoryStart)
    ? window.inventoryStart
    : Math.max(0, window.slots.length - 36);

  let firstBed = -1;

  for (let slot = 0; slot < inventoryStart; slot++) {
    const item = window.slots[slot];
    if (!item || typeof item.name !== 'string') continue;

    if (item.name === 'red_bed') return slot;
    if (firstBed === -1 && item.name.endsWith('_bed')) firstBed = slot;
  }

  return firstBed;
}

async function runHomeLoop(entry, generation) {
  const bot = entry.bot;

  try {
    while (entry.looping && entry.bot === bot && entry.generation === generation) {
      if (!bot.player) {
        entry.detail = 'Waiting for player spawn';
        await delay(500);
        continue;
      }

      entry.detail = 'Sending /home';
      bot.chat(HOME_COMMAND);

      let window = null;
      while (entry.looping && entry.bot === bot && entry.generation === generation) {
        window = bot.currentWindow;
        if (window) break;
        entry.detail = 'Waiting for /home menu';
        await delay(200);
      }
      if (!entry.looping || entry.bot !== bot || entry.generation !== generation) break;

      let slot = -1;
      while (entry.looping && entry.bot === bot && entry.generation === generation) {
        if (!bot.currentWindow) break;
        window = bot.currentWindow;
        slot = findBedSlot(window);
        if (slot >= 0) break;
        entry.detail = 'Menu open; waiting for a bed';
        await delay(250);
      }
      if (!entry.looping || entry.bot !== bot || entry.generation !== generation) break;
      if (slot < 0 || !bot.currentWindow) {
        await delay(500);
        continue;
      }

      const clickedWindow = bot.currentWindow;
      entry.detail = 'Clicking bed';
      await bot.clickWindow(slot, 0, 0);

      entry.detail = 'Waiting 0.5 seconds before closing';
      await delay(MENU_CLOSE_DELAY_MS);

      if (bot.currentWindow && bot.currentWindow === clickedWindow) {
        bot.closeWindow(clickedWindow);
      }

      entry.detail = 'Menu closed; waiting 7 seconds';
      await delay(HOME_REPEAT_DELAY_MS);
    }
  } catch (error) {
    entry.detail = 'Home Loop error: ' + safeText(error).slice(0, 100);
  } finally {
    if (entry.generation === generation) {
      entry.looping = false;
      entry.loopTask = null;
      if (entry.state === 'Online' || entry.state === 'Connected') {
        entry.detail = 'Home Loop stopped';
      }
    }
  }
}

function setLoop(username, enabled) {
  const entry = getAccount(username);
  if (!entry) throw new Error('Unknown account name.');
  if (enabled && !entry.bot) throw new Error(username + ' is not connected.');

  if (enabled) {
    if (entry.looping) return;
    entry.looping = true;
    const generation = entry.generation;
    entry.loopTask = runHomeLoop(entry, generation);
    entry.detail = 'Home Loop starting';
  } else {
    entry.looping = false;
    entry.detail = 'Home Loop stopped';
  }
}

function sendJson(response, statusCode, value) {
  response.writeHead(statusCode, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store'
  });
  response.end(JSON.stringify(value));
}

async function readBody(request) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    if (size > 16 * 1024) throw new Error('Request body too large.');
    chunks.push(chunk);
  }
  if (chunks.length === 0) return {};
  return JSON.parse(Buffer.concat(chunks).toString('utf8'));
}

const server = http.createServer(async (request, response) => {
  if (request.socket.remoteAddress !== '127.0.0.1' && request.socket.remoteAddress !== '::1') {
    return sendJson(response, 403, { error: 'Local requests only.' });
  }
  if (request.headers['x-homeloop-token'] !== TOKEN) {
    return sendJson(response, 403, { error: 'Invalid local token.' });
  }

  try {
    const url = new URL(request.url, 'http://127.0.0.1');

    if (request.method === 'GET' && url.pathname === '/status') {
      return sendJson(response, 200, publicState());
    }

    const body = await readBody(request);

    if (request.method === 'POST' && url.pathname === '/connect') {
      const { host, port } = validateServer(body);
      connectAccount(body.username, host, port);
      return sendJson(response, 200, { ok: true });
    }

    if (request.method === 'POST' && url.pathname === '/connect-all') {
      const { host, port } = validateServer(body);
      sendJson(response, 200, { ok: true });
      (async () => {
        for (const username of ACCOUNT_NAMES) {
          const entry = getAccount(username);
          if (entry.bot || entry.state === 'Connecting') {
            await delay(900);
            continue;
          }
          try { connectAccount(username, host, port); } catch (error) {
            entry.state = 'Error';
            entry.detail = safeText(error).slice(0, 120);
          }
          await delay(1200);
        }
      })();
      return;
    }

    if (request.method === 'POST' && url.pathname === '/disconnect') {
      disconnectAccount(body.username);
      return sendJson(response, 200, { ok: true });
    }

    if (request.method === 'POST' && url.pathname === '/disconnect-all') {
      for (const username of ACCOUNT_NAMES) disconnectAccount(username);
      return sendJson(response, 200, { ok: true });
    }

    if (request.method === 'POST' && url.pathname === '/loop') {
      setLoop(body.username, Boolean(body.enabled));
      return sendJson(response, 200, { ok: true });
    }

    if (request.method === 'POST' && url.pathname === '/loop-all') {
      for (const username of ACCOUNT_NAMES) {
        const entry = getAccount(username);
        if (body.enabled && entry.bot) setLoop(username, true);
        if (!body.enabled && entry.looping) setLoop(username, false);
      }
      return sendJson(response, 200, { ok: true });
    }

    if (request.method === 'POST' && url.pathname === '/shutdown') {
      sendJson(response, 200, { ok: true });
      for (const username of ACCOUNT_NAMES) {
        try { disconnectAccount(username); } catch {}
      }
      server.close(() => process.exit(0));
      setTimeout(() => process.exit(0), 1500).unref();
      return;
    }

    return sendJson(response, 404, { error: 'Not found.' });
  } catch (error) {
    return sendJson(response, 400, { error: safeText(error) });
  }
});

server.on('error', error => {
  process.stderr.write('HTTP server error: ' + safeText(error) + '\n');
  process.exit(1);
});

if (!TOKEN || !Number.isInteger(PORT) || PORT < 1 || PORT > 65535) {
  process.stderr.write('Missing or invalid local server arguments.\n');
  process.exit(1);
}

server.listen(PORT, '127.0.0.1', () => {
  process.stdout.write('Home Loop bot engine listening on 127.0.0.1:' + PORT + '\n');
});

process.on('SIGINT', () => {
  for (const username of ACCOUNT_NAMES) {
    try { disconnectAccount(username); } catch {}
  }
  server.close(() => process.exit(0));
});
