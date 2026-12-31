import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {setTimeout as sleep} from 'node:timers/promises';

export async function run(base) {
    async function api(path, body, method = body ? 'POST' : 'GET', expected = null, jwt = token) {
        const response = await fetch(base + '/v1/' + path, {
            method, headers: {'Content-Type':'application/json', ...(jwt ? {Authorization:'Bearer ' + jwt} : {})},
            body: body ? JSON.stringify(body) : undefined, signal: AbortSignal.timeout(35000)
        });
        const text = await response.text();
        assert.ok(expected ? response.status === expected : response.ok,
            method + ' ' + path + ' returned ' + response.status + ' ' + (response.ok ? '' : text.slice(0, 400)));
        return text ? JSON.parse(text) : null;
    }
    async function waitFor(label, fn) {
        for (let i = 0; i < 90; i++) {
            const result = await fn();
            if (result) return result;
            await sleep(250);
        }
        assert.fail('Timed out waiting for ' + label);
    }
    const register = async role => (await api('auth/register', {
        email: randomUUID() + '@example.com', tenantName: 'Workflow test', password: randomUUID(), role
    }, 'POST', 201, null)).access_token;
    const token = await register('OWNER');
    const second = await register('OWNER');
    const staff = await register('STAFF');
    await api('policies', null, 'GET', 403, staff);
    await api('commitments', null, 'GET', 401, null);
    const history = () => api('notifications');
    assert.equal((await history()).mock, true, 'Tests require mock delivery');
    const doc = 'knowledge/documents/' + randomUUID();
    await api(doc, {kind:'faq', title:'Opening hours', body:'Our shop opens at 9 am.'}, 'PUT');
    const question = {question:'What are your opening hours?'};
    const answer = await api('knowledge/ask', question);
    assert.equal(answer.sources.length, 1);
    assert.match(answer.answer, /9 am/);
    assert.equal((await api('knowledge/ask', question, 'POST', 200, second)).mode, 'no_match');
    console.log('Gateway, roles and tenant-isolated knowledge passed');
    const item = async sku => api('items', {name: sku, sku, pricePaise: 1250});
    assert.match(await (await fetch(base + '/')).text(), /DayClose Voice Assistant/);
    const product = await item('Green Tea');
    const other = await item('Coffee');
    const locationId = (await api('locations', {name:'Shop'})).id;
    for (const p of [product, other]) await api('stock/receive', {itemId:p.id, locationId, qty:10});
    await api('stock/receive', {itemId:product.id, locationId, qty:50}, 'POST', 409, second);
    const stock = (p = product) => api('stock/' + p.id + '/' + locationId);
    const customerRef = '+12025550123';
    const chat = (message, sessionId) => api('calls/chat', {message, sessionId, customerRef});
    const call = await chat(question.question);
    assert.match(call.reply, /9 am/);
    await api('calls/chat', {message:'yes', sessionId:call.sessionId}, 'POST', 404, second);
    assert.match((await chat('Do you have Green Tea?', call.sessionId)).reply, /10 available/);
    assert.match((await chat('Reserve two', call.sessionId)).reply, /confirm/i);
    assert.equal((await stock()).reserved, 0);
    const {commitmentId:id} = await chat('yes', call.sessionId);
    assert.ok(id);
    assert.equal((await chat('yes', call.sessionId)).commitmentId, null);
    assert.equal((await stock()).reserved, 2);
    await api('calls/session/' + call.sessionId, null, 'DELETE');
    await api('calls/chat', {message:'yes', sessionId:call.sessionId}, 'POST', 404);
    console.log('Voice knowledge, live stock, confirmation and end call passed');

    const order = id => api('commitments/' + id);
    const review = (id, action = 'approve', expected = 202) =>
        api('commitments/' + id + '/' + action, {reason:'Test decision'}, 'POST', expected);
    const notice = async (id, templateId) => waitFor(templateId, async () =>
        (await history()).notifications.find(n => n.templateId === templateId &&
            JSON.parse(n.templateData).commitment_id === id && n.status === 'SENT'));
    assert.equal((await order(id)).state, 'PENDING_APPROVAL');
    await api('commitments/' + id, null, 'GET', 404, second);
    await Promise.all([review(id), review(id)]);
    await review(id, 'reject', 409);
    const sms = await notice(id, 'commitment_approved');
    assert.match(sms.messageBody, /25\.00/);
    assert.equal((await order(id)).state, 'COMMITTED');
    assert.equal((await stock()).onHand, 8);
    assert.equal((await stock()).reserved, 0);
    assert.equal((await history()).notifications.length, 1);
    assert.equal((await api('notifications', null, 'GET', 200, second)).notifications.length, 0);
    console.log('Concurrent approval, inventory commit and one customer notification passed');

    async function create(products, qty, pricePaise = 1250) {
        const commitmentId = randomUUID();
        const lines = [];
        for (const p of products) {
            const input = {commitmentId, customerRef, itemId:p.id, locationId, qty};
            const hold = await api('reservations', input);
            lines.push({itemId:p.id, locationId, qty, reservationId:hold.reservation_id, pricePaise});
        }
        const body = {type:'order', customerRef, commitmentId, lines};
        const result = await api('commitments', body);
        assert.equal((await api('commitments', body)).id, result.id);
        return result;
    }
    const policy = 'policies/' + randomUUID();
    const rule = {name:'Small orders', enabled:true, priority:10, action:'auto_approve',
        conditions:{type:'order', max_total_paise:2500, max_quantity:2}};
    await api(policy, {...rule, conditions:{unknown:1}}, 'PUT', 400);
    await api(policy, rule, 'PUT');
    const auto = await create([product], 2);
    assert.equal(auto.state, 'APPROVED');
    await notice(auto.id, 'commitment_approved');
    assert.equal((await stock()).onHand, 6);
    const manual = await create([product], 3);
    assert.equal(manual.state, 'PENDING_APPROVAL');
    await review(manual.id, 'reject');
    await notice(manual.id, 'commitment_rejected');
    assert.equal((await stock()).reserved, 0);
    const invalid = await create([product, other], 1, 1);
    await notice(invalid.id, 'commitment_failed');
    assert.equal((await order(invalid.id)).state, 'FAILED');
    assert.equal((await stock()).onHand, 6);
    assert.equal((await stock(other)).onHand, 10);
    assert.equal((await stock(other)).reserved, 0);
    assert.equal((await stock()).reserved, 0);
    const override = 'policies/' + randomUUID();
    await api(override, {...rule, action:'require_approval'}, 'PUT');
    const blocked = await create([other], 1);
    assert.equal(blocked.state, 'PENDING_APPROVAL');
    await review(blocked.id, 'reject');
    await notice(blocked.id, 'commitment_rejected');
    await api(override, null, 'DELETE');
    await api(policy, null, 'DELETE');
    const expired = randomUUID();
    const held = await api('reservations', {itemId:other.id, commitmentId:expired, locationId, qty:1,
        customerRef, ttl:'1 second'});
    await api('commitments', {type:'order', customerRef, lines:[{itemId:other.id, locationId, qty:1,
        pricePaise:1250, reservationId:held.reservation_id}]});
    await sleep(1100);
    await review(expired);
    await notice(expired, 'commitment_failed');
    assert.equal((await order(expired)).state, 'FAILED');
    assert.equal((await stock(other)).onHand, 10);
    assert.equal((await stock(other)).reserved, 0);
    const reminder = await api('notifications', {channel:'SMS', templateId:'reminder', recipient:customerRef,
        data:{message:'Collect at 4 pm.'}, scheduledAt:new Date(Date.now() + 1000).toISOString()});
    const scheduled = async () => (await history()).notifications.find(n => n.id === reminder.id);
    assert.equal((await scheduled()).status, 'PENDING');
    await waitFor('reminder', async () => (await scheduled()).status === 'SENT');
    console.log('Rule precedence, expired stock and scheduled reminders passed');
    await api(doc, null, 'DELETE');
    assert.equal((await api('knowledge/ask', question)).mode, 'no_match');
    console.log('Auto-approval boundary, rejection, all-or-none failure and release passed');
}
