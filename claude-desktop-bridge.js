// Connects Claude Desktop, which starts local MCP servers as programs, to the OSRS MCP plugin,
// which serves over local HTTP. Each line on stdin is a JSON-RPC message; replies go to stdout.
//
// Claude Desktop starts this once at launch, often before RuneLite is open. The server's
// description and tool list are therefore saved next to this file and reused while it is closed.
'use strict';

const fs = require('fs');
const path = require('path');
const readline = require('readline');

const url = process.argv[2] || 'http://127.0.0.1:8787/mcp';
const cacheFile = path.join(__dirname, '.bridge-cache.json');
const CACHED = ['initialize', 'server/discover', 'tools/list'];
const VERSION_KEY = 'io.modelcontextprotocol/protocolVersion';

let version; // agreed in the initialize handshake

function readCache() {
	try {
		return JSON.parse(fs.readFileSync(cacheFile, 'utf8'));
	} catch {
		return {};
	}
}

async function forward(msg) {
	const requested = msg.params?._meta?.[VERSION_KEY];
	const headers = {
		'Content-Type': 'application/json',
		Accept: 'application/json, text/event-stream',
		'Mcp-Method': msg.method,
	};
	if (requested || version) headers['MCP-Protocol-Version'] = requested || version;
	if (msg.method === 'tools/call') headers['Mcp-Name'] = msg.params?.name;
	const response = await fetch(url, {method: 'POST', headers, body: JSON.stringify(msg), signal: AbortSignal.timeout(60_000)});
	const text = await response.text();
	return text ? JSON.parse(text) : null;
}

function offline(msg) {
	const saved = readCache()[msg.method];
	if (saved) return {jsonrpc: '2.0', id: msg.id, result: saved};
	if (msg.method === 'ping') return {jsonrpc: '2.0', id: msg.id, result: {}};
	const text = 'RuneLite is not running with the OSRS MCP plugin. Ask the player to start it, then try again.';
	if (msg.method === 'tools/call') {
		return {jsonrpc: '2.0', id: msg.id, result: {resultType: 'complete', content: [{type: 'text', text}], isError: true}};
	}
	return {jsonrpc: '2.0', id: msg.id, error: {code: -32000, message: text}};
}

readline.createInterface({input: process.stdin}).on('line', async line => {
	if (!line.trim()) return;
	let msg;
	try {
		msg = JSON.parse(line);
	} catch {
		return;
	}
	if (!msg.method) return;

	let reply;
	try {
		reply = await forward(msg);
		if (reply?.result && CACHED.includes(msg.method)) {
			fs.writeFileSync(cacheFile, JSON.stringify({...readCache(), [msg.method]: reply.result}));
		}
	} catch (e) {
		console.error(`${msg.method}: ${e.cause?.code || e.message}`);
		reply = offline(msg);
	}
	if (msg.id === undefined || !reply) return;
	if (msg.method === 'initialize') version = reply.result?.protocolVersion;
	process.stdout.write(JSON.stringify(reply) + '\n');
});
