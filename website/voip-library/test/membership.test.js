'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { createMembershipSweep, startMembershipSweep } = require('../src/membership');
const { createLiveKitTokenIssuer } = require('../src/livekit');

const quiet = { warn() {} };

function setup({ members = ['alice', 'bob'], inRoom = ['alice', 'bob', 'carol'], status = 'active', chat, call } = {}) {
    const room = new Set(inRoom);
    const removed = [];
    const ended = [];
    const left = [];
    const record = call === undefined ? {
        callId: '1', callerId: 'alice', conversationId: 'chat', status,
        participants: { bob: { status: 'accepted' }, carol: { status: 'accepted' } }
    } : call;
    const liveKit = {
        async listRoomNames() { return ['call-1', 'another-room']; },
        async listIdentities(name) {
            assert.equal(name, 'call-1');
            return [...room];
        },
        async removeParticipant(name, identity) {
            removed.push(identity);
            room.delete(identity);
        },
        async endRoom(name) { ended.push(name); }
    };
    const callStore = {
        async getCall() { return record; },
        async leaveCall(callId, userId) {
            left.push(userId);
            record.participants[userId] = { status: 'declined' };
            const others = Object.values(record.participants).filter((p) => p.status === 'accepted').length;
            return { ...record, status: others + 1 <= 1 ? 'ended' : 'active' };
        }
    };
    const loadConversation = chat || (async () => ({ type: 'GROUP', participantIds: members }));
    const sweep = createMembershipSweep({ callStore, loadConversation, liveKit, logger: quiet });
    return { sweep, liveKit, removed, ended, left };
}

test('removes somebody who left the chat and keeps the others in the call', async () => {
    const { sweep, removed, left, ended } = setup();
    await sweep();
    assert.deepEqual(removed, ['carol']);
    assert.deepEqual(left, ['carol']);
    assert.deepEqual(ended, []);
});

test('revokes the token of a removed member who is not connected just now', async () => {
    const { sweep, liveKit, left } = setup({ inRoom: ['alice', 'bob'] });
    const revoked = [];
    liveKit.removeParticipant = async (name, identity) => {
        revoked.push(identity);
        throw Object.assign(new Error('participant does not exist'), { code: 'not_found' });
    };
    await sweep();
    assert.deepEqual(revoked, ['carol']);
    assert.deepEqual(left, ['carol']);
});

test('ends the call when nobody is left to talk to', async () => {
    const { sweep, ended } = setup({ members: ['alice'], inRoom: ['alice', 'bob'] });
    await sweep();
    assert.deepEqual(ended, ['call-1']);
});

test('tries a failed removal again on the next run', async () => {
    const { sweep, liveKit, removed, left } = setup();
    const remove = liveKit.removeParticipant;
    liveKit.removeParticipant = async () => { throw new Error('unavailable'); };
    await sweep();
    assert.deepEqual(left, []);
    liveKit.removeParticipant = remove;
    await sweep();
    assert.deepEqual(removed, ['carol']);
});

test('a chat that cannot be read removes nobody', async () => {
    const { sweep, removed } = setup({ chat: async () => { throw new Error('offline'); } });
    await sweep();
    assert.deepEqual(removed, []);
});

test('a closed or deleted chat has nobody in its calls', async () => {
    for (const chat of [null, { participantIds: ['alice', 'bob'], closedAt: 1 }]) {
        const { sweep, removed } = setup({ chat: async () => chat });
        await sweep();
        assert.ok(removed.includes('alice'));
    }
});

test('closes a room left open by an ended call and leaves unknown rooms alone', async () => {
    const finished = setup({ status: 'ended' });
    await finished.sweep();
    assert.deepEqual(finished.ended, ['call-1']);
    const unknown = setup({ call: null });
    await unknown.sweep();
    assert.deepEqual([unknown.ended, unknown.removed], [[], []]);
});

test('runs again after a failure and stops when asked', async () => {
    let runs = 0;
    await new Promise((resolve) => {
        const stop = startMembershipSweep(async () => {
            if (++runs === 1) throw new Error('unavailable');
            stop();
            resolve();
        }, { intervalMs: 1, logger: quiet });
    });
    assert.equal(runs, 2);
});

test('removing from LiveKit also revokes the tokens issued before', async () => {
    const calls = [];
    const issuer = createLiveKitTokenIssuer({
        serverUrl: 'wss://livekit.example.test', apiKey: 'k', apiSecret: 'test-api-secret', clock: () => 10_000,
        roomService: { async removeParticipant(...args) { calls.push(args); } }
    });
    await issuer.removeParticipant('call-1', 'carol');
    assert.deepEqual(calls, [['call-1', 'carol', { revokeTokenTs: 11n }]]);
    const { token } = await issuer.issueToken('carol', 'call-1');
    const payload = JSON.parse(Buffer.from(token.split('.')[1], 'base64url').toString());
    assert.equal(payload.exp - payload.nbf, 300);
});
