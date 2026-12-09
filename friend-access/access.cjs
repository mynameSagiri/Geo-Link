'use strict';
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const {spawn} = require('node:child_process');
const listenPort = 18765;
const apiPort = Number(process.env.GEOLINK_PORT || 18763);
const state = path.join(process.env.LOCALAPPDATA, 'GeoLinkDesktop', 'friend-access');
const controlFile = path.join(state, 'control');
const linkFile = path.join(__dirname, 'Friend-Invite.txt');

async function statusOrStop() {
    const key = fs.readFileSync(controlFile, 'utf8');
    const pathName = process.argv[2] === 'stop' ? '/stop' : '/status';
    const res = await fetch('http://127.0.0.1:' + listenPort + pathName, {
        method: 'POST', headers: {'x-control':key}, signal:AbortSignal.timeout(3000)
    });
    if (!res.ok) throw Error('Session unavailable.');
    console.log(await res.text());
}

function start() {
    const resumed = process.env.GEOLINK_RESUME_KEY;
    delete process.env.GEOLINK_RESUME_KEY;
    const secret = /^[0-9a-f]{48}$/.test(resumed || '') ? resumed : crypto.randomBytes(24).toString('hex');
    const control = crypto.randomBytes(24).toString('hex');
    const prefix = '/' + secret;
    let tunnel;
    let address;
    let stopping = false;
    const routes = {
        GET: /^\/api\/(health|games(?:\/\d+\/media\/\d+)?|friends|places|inbox|profile|profiles\/\d+(?:\/avatar|\/photos\/\d+\/(?:thumb|image))?|map\/(?:initial|[a-f0-9-]{36})|places\/\d+\/(?:photo|thumbnail|comments|gallery\/\d+\/(?:thumb|image)))$/,
        DELETE: /^\/api\/(places\/\d+|profile\/photos\/\d+)$/,
        POST: /^\/api\/(games(?:\/\d+\/(?:invite|join|decline|start|submit|vote|final-vote|rematch|leave))?|register|login|logout|friends|places|profile(?:\/photos)?|friends\/\d+\/accept|places\/\d+\/(?:publish|comments|gallery|share\/\d+))$/
    };
    const server = http.createServer({requestTimeout:120000,headersTimeout:10000}, (req,res) => {
        const fail = (code) => { res.writeHead(code,{'Cache-Control':'no-store'}); res.end(); };
        if (req.method === 'POST' && req.headers['x-control'] === control) {
            if (req.url === '/stop') {res.end('Access closed.');setImmediate(shutdown);return;}
            if (req.url === '/status') {res.end(address || 'Starting...');return;}
        }
        if (!req.url.startsWith(prefix+'/api/')) return fail(404);
        const route = req.url.slice(prefix.length);
        if (!routes[req.method]?.test(route)) return fail(404);
        const galleryUpload = req.method === 'POST' && (route === '/api/places' || /^\/api\/places\/\d+\/gallery$/.test(route));
        const memeUpload = req.method === 'POST' && /^\/api\/games\/\d+\/submit$/.test(route);
        const limit = (galleryUpload ? 44 : memeUpload ? 9 : 6) * 1024 * 1024;
        if (Number(req.headers['content-length'] || 0) > limit) return fail(413);
        let size = 0;
        const chunks = [];
        req.on('data',chunk=>{
            size += chunk.length;
            if (size <= limit) chunks.push(chunk);
            else if (!res.headersSent) fail(413);
        });
        req.on('error',()=>res.destroy());
        req.on('end',()=>{
            if(res.headersSent) return;
            const headers = {'content-length':size};
            if(req.headers.authorization) headers.authorization=req.headers.authorization;
            if(req.method === 'POST') headers['content-type']='application/json';
            const upstream=http.request({hostname:'127.0.0.1',port:apiPort,path:route,method:req.method,headers,timeout:(galleryUpload || memeUpload)?120000:25000}, response=>{
                res.writeHead(response.statusCode,{'content-type':response.headers['content-type'] || 'application/json','cache-control':'no-store'});
                response.on('error',()=>res.destroy());
                response.pipe(res);
            });
            upstream.on('error',()=>{ if(!res.headersSent)fail(502);else res.destroy(); });
            upstream.on('timeout',()=>upstream.destroy());
            res.on('close',()=>upstream.destroy());
            upstream.end(Buffer.concat(chunks,size));
        });
    });
    server.on('error',e=>{console.error(e.message);process.exitCode=1;});
    function shutdown() {
        if(stopping) return;
        stopping=true;
        if(tunnel && tunnel.exitCode===null) tunnel.kill();
        server.close(); server.closeAllConnections();
        for(const file of [linkFile,controlFile]) {try{fs.unlinkSync(file);}catch{}}
    }
    process.on('SIGINT',shutdown); process.on('SIGTERM',shutdown);
    server.listen(listenPort,'127.0.0.1',()=>{
        fs.mkdirSync(state,{recursive:true});
        fs.writeFileSync(controlFile,control);
        fs.writeFileSync(linkFile,'Подключение запускается…','utf8');
        const log = fs.createWriteStream(path.join(state,'tunnel.log'),{flags:'w'});
        tunnel=spawn('ngrok.exe',['http','http://127.0.0.1:'+listenPort,'--inspect=false','--log=stdout','--log-format=json'],
            {cwd:__dirname,windowsHide:true,stdio:['ignore','pipe','pipe']});
        let pending='';
        function output(chunk) {
            const text=chunk.toString();
            log.write(text);
            pending=(pending+text).slice(-5000);
            const lines=pending.split('\n');
            pending=lines.pop();
            for(const line of lines) {
                let event;
                try {event=JSON.parse(line);} catch {continue;}
                if(event.msg!=='started tunnel' || !event.url?.startsWith('https://')) continue;
                address=new URL(event.url).origin+prefix+'/api';
                fs.writeFileSync(linkFile,address+'\r\n','utf8');
                console.log('Friend-Invite.txt is ready. Keep the host online.');
            }
        }
        tunnel.stdout.on('data',output);tunnel.stderr.on('data',output);
        tunnel.on('error',e=>{console.error(e.message);shutdown();process.exitCode=1;});
        tunnel.on('exit',code=>{log.end();shutdown();process.exitCode=code || 0;});
    });
}

if (['stop','status'].includes(process.argv[2])) {
    statusOrStop().catch(()=>{console.error('No active sharing session.');process.exitCode=1;});
} else start();
