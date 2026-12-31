// Disposable JVMs, local PostgreSQL and RabbitMQ only. No provider credentials.
import {spawn} from 'node:child_process';
import {readdirSync} from 'node:fs';
import {join} from 'node:path';
import {setTimeout as sleep} from 'node:timers/promises';
import {run} from './workflow.mjs';

const serve = process.argv.includes('--serve');
const names = ['api-gateway', 'auth-service', 'inventory-service', 'commitment-service',
    'knowledge-service', 'notification-service', 'voice-agent-service'];
const base = i => 'http://127.0.0.1:' + (18080 + i);
const env = {
    SERVER_ADDRESS: '127.0.0.1',
    SPRING_PROFILES_ACTIVE: 'live',
    RABBITMQ_HOST: '127.0.0.1',
    RABBITMQ_PORT: process.env.RABBITMQ_PORT || '5672',
    AUTH_JWKS_URL: base(1) + '/v1/auth/.well-known/jwks.json'
};
if (serve && process.env.KNOWLEDGE_MODEL) env.KNOWLEDGE_MODEL = process.env.KNOWLEDGE_MODEL;
for (const key of ['SystemRoot', 'TEMP', 'TMP', 'PATH', 'HOME', 'USERPROFILE', 'LANG']) {
    if (process.env[key]) env[key] = process.env[key];
}
names.forEach((name, i) => env[name.replaceAll('-', '_').toUpperCase() + '_URI'] = base(i));
const children = [];
const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', 'java') : 'java';
async function start(i) {
    const name = names[i];
    const dir = join('services', name, 'build', 'libs');
    const jar = readdirSync(dir).find(f => f.endsWith('.jar') && !f.endsWith('-plain.jar'));
    const db = name.split('-')[0];
    const child = spawn(java, ['-XX:TieredStopAtLevel=1', '-XX:ActiveProcessorCount=2', '-XX:+UseSerialGC',
        '-Xms20m', '-Xmx96m', '-jar', join(dir, jar), '--spring.datasource.hikari.maximum-pool-size=4',
        '--dayclose.notification.poll-interval-ms=200', '--dayclose.outbox.poll-interval-ms=200',
        '--logging.level.root=WARN', '--dayclose.sms.enabled=false'],
        {windowsHide: true, stdio: ['ignore', 'pipe', 'pipe'], env: {...env, SERVER_PORT: String(18080+i),
            SPRING_DATASOURCE_URL: 'jdbc:postgresql://127.0.0.1:' + (process.env.PGPORT || '5432') + '/dayclose_' + db}});
    children.push(child);
    for (const stream of [child.stdout, child.stderr]) stream.on('data', data => {
        if (!String(data).includes('Using generated security password')) process.stderr.write(name + ' ' + data);
    });
    for (let j = 0; j < 180; j++) {
        if (child.exitCode !== null || child.signalCode) throw new Error(name + ' exited');
        try {
            const result = await fetch(base(i) + '/actuator/health', {signal: AbortSignal.timeout(3000)});
            if (result.ok) { console.log(name + ' ready'); return; }
        } catch { /* starting */ }
        await sleep(500);
    }
    throw new Error(name + ' did not become healthy');
}
try {
    await Promise.all([1, 2, 3].map(start));
    await Promise.all([0, 4, 5, 6].map(start));
    if (serve) {
        console.log('DayClose is ready at ' + base(0) + '. Press Ctrl+C to stop.');
        await new Promise(resolve => {
            process.once('SIGINT', resolve);
            process.once('SIGTERM', resolve);
            for (const child of children) child.once('exit', resolve);
        });
    } else {
        await run(base(0));
    }
} finally {
    for (const child of children) child.kill();
}
