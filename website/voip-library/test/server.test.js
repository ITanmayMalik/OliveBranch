'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { createApiServer } = require('../src/server');

const KEY = 'test-call-key-0001';

function createDependencies() {
    const calls = new Map([
        ['call-1', {
            callId: 'call-1',
            callerId: 'alice',
            callerName: 'Alice',
            name: 'Support',
            conversationId: 'conversation-1',
            callKey: KEY,
            status: 'active',
            participants: {
                bob: { status: 'accepted' },
                carol: { status: 'pending' }
            }
        }]
    ]);
    const conversations = new Map([
        ['conversation-1', {
            type: 'GROUP',
            participantIds: ['alice', 'bob', 'carol', 'missing-user'],
            participantUsernames: { alice: 'alice_real', bob: 'bob_real', carol: 'carol_real' }
        }]
    ]);
    const invitations = [];
    const endedRooms = [];
    const deviceTokens = new Map();
    const callStore = {
        async getCall(callId) {
            return calls.get(callId) ?? null;
        },
        async listCallsFor(userId) {
            return [...calls.values()].filter((call) =>
                call.callerId === userId || call.participants[userId]?.status != null
            );
        },
        async listInvitations(userId) {
            return [...calls.entries()]
                .filter(([, call]) =>
                    call.status === 'active' && call.participants[userId]?.status === 'pending'
                )
                .map(([callId, call]) => ({
                    callId,
                    callerId: call.callerId,
                    name: call.callerName || call.name,
                    status: 'pending'
                }));
        },
        async createCall(name, { callerId, callerName, conversationId, callKey, participantIds }) {
            const call = {
                callId: 'new-call',
                name,
                callerId,
                callerName,
                conversationId,
                callKey,
                status: 'active',
                participants: Object.fromEntries(
                    participantIds.map((id) => [id, { status: 'pending' }])
                )
            };
            calls.set(call.callId, call);
            return call;
        },
        async respondToInvitation(callId, userId, accepted) {
            const call = calls.get(callId);
            if (!call || call.participants[userId]?.status !== 'pending') return null;
            call.participants[userId] = { status: accepted ? 'accepted' : 'declined' };
            return call;
        },
        async refuseOutdated(callId, userId) {
            calls.get(callId).participants[userId] = { status: 'declined' };
        },
        async leaveCall(callId, userId) {
            const call = calls.get(callId);
            const isCaller = call?.callerId === userId && !call?.callerLeftAt;
            const isAcceptedInvitee = call?.participants[userId]?.status === 'accepted';
            if (!call || call.status !== 'active' || (!isCaller && !isAcceptedInvitee)) return null;
            if (isCaller) call.callerLeftAt = Date.now();
            else call.participants[userId] = { status: 'declined' };
            const acceptedInvitees = Object.values(call.participants)
                .filter(({ status }) => status === 'accepted').length;
            const connectedCount = (call.callerLeftAt ? 0 : 1) + acceptedInvitees;
            if (connectedCount <= 1) {
                call.status = 'ended';
                call.endReason = 'not_enough_participants';
            }
            return call;
        },
        async rejoinCall(callId, userId) {
            const call = calls.get(callId);
            if (!call || call.status !== 'active') return null;
            const connectedCount = (call.callerLeftAt ? 0 : 1) +
                Object.values(call.participants).filter(({ status }) => status === 'accepted').length;
            if (connectedCount < 2) return null;
            if (call.callerId === userId && call.callerLeftAt) delete call.callerLeftAt;
            else if (call.participants[userId]?.status === 'declined') {
                call.participants[userId] = { status: 'accepted' };
            } else return null;
            return call;
        },
        async endCall(callId, endedBy) {
            const call = calls.get(callId);
            if (!call || call.status !== 'active') return false;
            call.status = 'ended';
            call.endedBy = endedBy;
            return true;
        },
        async registerFcmToken(userId, deviceId, token) {
            deviceTokens.set(`${userId}/${deviceId}`, token);
        },
        async unregisterFcmToken(userId, deviceId) {
            deviceTokens.delete(`${userId}/${deviceId}`);
        }
    };

    return {
        calls,
        conversations,
        loadConversation: async (id) => conversations.get(id) ?? null,
        loadUsername: async (uid) => `${uid}_account`,
        invitations,
        endedRooms,
        deviceTokens,
        callStore,
        verifyIdToken: async (token) => {
            const identities = {
                'token-alice': { uid: 'alice', email: 'alice@example.test' },
                'token-bob': { uid: 'bob' },
                'token-carol': { uid: 'carol' },
                'token-staff': { uid: 'alice', role: 'STAFF' },
                'token-outsider': { uid: 'outsider' }
            };
            return identities[token] ?? null;
        },
        async verifyUserIds(userIds) {
            return userIds.every((userId) => ['bob', 'carol'].includes(userId));
        },
        liveKit: {
            async issueToken(identity, roomName) {
                return {
                    serverUrl: 'wss://livekit.example.test',
                    roomName,
                    token: `signed-${identity}`
                };
            },
            async endRoom(roomName) {
                endedRooms.push(roomName);
            }
        },
        async sendInvitation(invitation) {
            invitations.push(invitation);
            return { sent: 1, failed: 0 };
        }
    };
}

async function startTestServer(context, dependencies = createDependencies()) {
    const server = createApiServer({
        ...dependencies,
        logger: { error() {} }
    });
    server.listen(0, '127.0.0.1');
    await new Promise((resolve) => server.once('listening', resolve));
    context.after(() => new Promise((resolve, reject) => {
        server.close((error) => error ? reject(error) : resolve());
    }));
    return `http://127.0.0.1:${server.address().port}`;
}

function authorized(token, extra = {}) {
    return { authorization: `Bearer ${token}`, ...extra };
}

test('GET /health is public', async (context) => {
    const baseUrl = await startTestServer(context);
    const response = await fetch(`${baseUrl}/health`);

    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), { status: 'ok' });
});

test('protected routes reject missing and invalid Firebase tokens', async (context) => {
    const baseUrl = await startTestServer(context);
    for (const headers of [{}, authorized('invalid')]) {
        const response = await fetch(`${baseUrl}/auth/verify`, {
            method: 'POST',
            headers
        });
        assert.equal(response.status, 401);
        assert.equal((await response.json()).error.code, 'unauthorized');
    }
});

test('POST /auth/verify returns verified Firebase identity claims', async (context) => {
    const baseUrl = await startTestServer(context);
    const response = await fetch(`${baseUrl}/auth/verify`, {
        method: 'POST',
        headers: authorized('token-alice')
    });

    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), {
        uid: 'alice',
        email: 'alice@example.test'
    });
});

test('legacy call-signaling routes persist calls and bind user IDs to Firebase identity', async (context) => {
        const dependencies = createDependencies();
        dependencies.calls.clear();
        const baseUrl = await startTestServer(context, dependencies);
        const created = await fetch(`${baseUrl}/api/calls`, {
            method: 'POST',
            headers: authorized('token-alice', { 'content-type': 'application/json' }),
            body: JSON.stringify({
                name: '  Product help ',
                callerId: 'alice',
                callerName: 'Alice',
                conversationId: 'conversation-1',
                callKey: KEY,
                encryption: 1,
                participantIds: ['carol']
            })
        });

        assert.equal(created.status, 201);
        assert.deepEqual(await created.json(), {
            callId: 'new-call',
            callerId: 'alice',
            name: 'carol_real',
            callerName: 'alice_real',
            conversationId: 'conversation-1',
            callKey: KEY,
            status: 'active',
            createdAt: 0,
            expiresAt: 0,
            acceptedAt: 0,
            endedAt: 0,
            endReason: '',
            participants: [
                { userId: 'alice', status: 'accepted' },
                { userId: 'carol', status: 'pending' }
            ],
            notificationFailures: []
        });
        assert.deepEqual(dependencies.invitations, [{
            recipientId: 'carol',
            callId: 'new-call',
            callerId: 'alice',
            callName: 'alice_real'
        }]);

        const invitations = await fetch(
            `${baseUrl}/api/calls/invitations?userId=carol`,
            { headers: authorized('token-carol') }
        );
        assert.deepEqual(await invitations.json(), {
            invitations: [{
                callId: 'new-call',
                callerId: 'alice',
                name: 'alice_real',
                status: 'pending'
            }]
        });

        const activeCalls = await fetch(`${baseUrl}/api/calls`, {
            headers: authorized('token-alice')
        });
        assert.deepEqual((await activeCalls.json()).calls.map(({ callId }) => callId), ['new-call']);

        const forgedIdentity = await fetch(`${baseUrl}/api/calls`, {
            method: 'POST',
            headers: authorized('token-bob', { 'content-type': 'application/json' }),
            body: JSON.stringify({
                name: 'Forged call',
                callerId: 'alice',
                conversationId: 'conversation-1',
                callKey: KEY,
                encryption: 1,
                participantIds: ['carol']
            })
        });
        assert.equal(forgedIdentity.status, 403);
        assert.equal((await forgedIdentity.json()).error.code, 'identity_mismatch');
});

test('legacy invitation routes accept and decline only the authenticated pending user', async (context) => {
        const dependencies = createDependencies();
        const baseUrl = await startTestServer(context, dependencies);
        const response = await fetch(`${baseUrl}/api/calls/call-1/accept`, {
            method: 'POST',
            headers: authorized('token-carol', { 'content-type': 'application/json' }),
            body: JSON.stringify({ userId: 'carol', encryption: 1 })
        });

        assert.equal(response.status, 200);
        const call = await response.json();
        assert.equal(call.participants.find(({ userId }) => userId === 'carol').status, 'accepted');

        const activeCalls = await fetch(`${baseUrl}/api/calls`, {
            headers: authorized('token-carol')
        });
        assert.deepEqual((await activeCalls.json()).calls.map(({ callId }) => callId), ['call-1']);

        const forged = await fetch(`${baseUrl}/api/calls/call-1/decline`, {
            method: 'POST',
            headers: authorized('token-bob', { 'content-type': 'application/json' }),
            body: JSON.stringify({ userId: 'carol' })
        });
        assert.equal(forged.status, 403);
        assert.equal((await forged.json()).error.code, 'identity_mismatch');

        dependencies.calls.get('call-1').participants.carol = { status: 'pending' };
        dependencies.calls.get('call-1').status = 'active';
        const declined = await fetch(`${baseUrl}/api/calls/call-1/decline`, {
            method: 'POST',
            headers: authorized('token-carol', { 'content-type': 'application/json' }),
            body: JSON.stringify({ userId: 'carol' })
        });
        assert.equal(declined.status, 200);
        assert.equal(dependencies.calls.get('call-1').status, 'active');
        assert.equal(dependencies.calls.get('call-1').participants.carol.status, 'declined');
        assert.deepEqual(dependencies.endedRooms, []);
});

test('call creation rejects participant IDs without Firebase accounts', async (context) => {
    const dependencies = createDependencies();
    const baseUrl = await startTestServer(context, dependencies);
    const response = await fetch(`${baseUrl}/api/calls`, {
        method: 'POST',
        headers: authorized('token-alice', { 'content-type': 'application/json' }),
        body: JSON.stringify({
            name: 'Invalid invite',
            callerId: 'alice',
            conversationId: 'conversation-1',
            callKey: KEY,
            encryption: 1,
            participantIds: ['missing-user']
        })
    });

    assert.equal(response.status, 400);
    assert.equal((await response.json()).error.code, 'invalid_participant');
    assert.equal(dependencies.calls.has('new-call'), false);
});

test('call creation keeps the call and reports failed invitation delivery', async (context) => {
    const dependencies = createDependencies();
    dependencies.sendInvitation = async () => {
        throw new Error('FCM unavailable');
    };
    const baseUrl = await startTestServer(context, dependencies);
    const response = await fetch(`${baseUrl}/api/calls`, {
        method: 'POST',
        headers: authorized('token-alice', { 'content-type': 'application/json' }),
        body: JSON.stringify({
            name: 'Delivery check',
            callerId: 'alice',
            conversationId: 'conversation-1',
            callKey: KEY,
            encryption: 1,
            participantIds: ['carol']
        })
    });

    assert.equal(response.status, 201);
    const call = await response.json();
    assert.equal(call.callId, 'new-call');
    assert.deepEqual(call.notificationFailures, ['carol']);
    assert.equal(dependencies.calls.has('new-call'), true);
});

test('call creation reports partial delivery to a participant device', async (context) => {
    const dependencies = createDependencies();
    dependencies.sendInvitation = async () => ({ sent: 1, failed: 1 });
    const baseUrl = await startTestServer(context, dependencies);
    const response = await fetch(`${baseUrl}/api/calls`, {
        method: 'POST',
        headers: authorized('token-alice', { 'content-type': 'application/json' }),
        body: JSON.stringify({
            name: 'Partial delivery',
            callerId: 'alice',
            conversationId: 'conversation-1',
            callKey: KEY,
            encryption: 1,
            participantIds: ['carol']
        })
    });

    assert.equal(response.status, 201);
    assert.deepEqual((await response.json()).notificationFailures, ['carol']);
});

test('POST /calls/token issues a room-scoped token only to accepted participants', async (context) => {
    const baseUrl = await startTestServer(context);
    const response = await fetch(`${baseUrl}/calls/token`, {
        method: 'POST',
        headers: authorized('token-bob', { 'content-type': 'application/json' }),
        body: JSON.stringify({ callId: 'call-1', encryption: 1 })
    });

    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), {
        callId: 'call-1',
        serverUrl: 'wss://livekit.example.test',
        roomName: 'call-call-1',
        token: 'signed-bob'
    });

    const pendingResponse = await fetch(`${baseUrl}/calls/token`, {
        method: 'POST',
        headers: authorized('token-carol', { 'content-type': 'application/json' }),
        body: JSON.stringify({ callId: 'call-1', encryption: 1 })
    });
    assert.equal(pendingResponse.status, 403);
    assert.equal((await pendingResponse.json()).error.code, 'not_a_call_member');
});

test('POST /calls/token rejects inactive calls and unknown call IDs', async (context) => {
    const dependencies = createDependencies();
    dependencies.calls.set('ended-call', { status: 'ended', callerId: 'alice' });
    const baseUrl = await startTestServer(context, dependencies);
    const options = {
        method: 'POST',
        headers: authorized('token-alice', { 'content-type': 'application/json' }),
        body: JSON.stringify({ callId: 'ended-call', encryption: 1 })
    };

    const inactive = await fetch(`${baseUrl}/calls/token`, options);
    assert.equal(inactive.status, 409);
    assert.equal((await inactive.json()).error.code, 'call_not_active');

    const missing = await fetch(`${baseUrl}/calls/token`, {
        ...options,
        body: JSON.stringify({ callId: 'missing', encryption: 1 })
    });
    assert.equal(missing.status, 404);
    assert.equal((await missing.json()).error.code, 'call_not_found');
});

test('a connected group ends when only one member remains', async (context) => {
    const dependencies = createDependencies();
    const baseUrl = await startTestServer(context, dependencies);
    dependencies.calls.get('call-1').participants.carol = { status: 'accepted' };
    const memberEnd = await fetch(`${baseUrl}/calls/end`, {
        method: 'POST',
        headers: authorized('token-bob', { 'content-type': 'application/json' }),
        body: JSON.stringify({ callId: 'call-1' })
    });
    assert.equal(memberEnd.status, 409);
    assert.equal((await memberEnd.json()).error.code, 'group_member_must_leave');

    const left = await fetch(`${baseUrl}/api/calls/call-1/leave`, {
        method: 'POST',
        headers: authorized('token-bob', { 'content-type': 'application/json' }),
        body: '{}'
    });
    assert.equal(left.status, 200);
    assert.equal(dependencies.calls.get('call-1').status, 'active');
    assert.equal(dependencies.calls.get('call-1').participants.bob.status, 'declined');
    assert.deepEqual(dependencies.endedRooms, []);

    const rejoined = await fetch(`${baseUrl}/api/calls/call-1/rejoin`, {
        method: 'POST',
        headers: authorized('token-bob', { 'content-type': 'application/json' }),
        body: '{"encryption":1}'
    });
    assert.equal(rejoined.status, 200);
    assert.equal(dependencies.calls.get('call-1').participants.bob.status, 'accepted');
    await fetch(`${baseUrl}/api/calls/call-1/leave`, {
        method: 'POST',
        headers: authorized('token-bob', { 'content-type': 'application/json' }),
        body: '{}'
    });

    const callerLeft = await fetch(`${baseUrl}/api/calls/call-1/leave`, {
        method: 'POST',
        headers: authorized('token-alice', { 'content-type': 'application/json' }),
        body: '{}'
    });
    assert.equal(callerLeft.status, 200);
    assert.equal(dependencies.calls.get('call-1').status, 'ended');
    assert.equal(dependencies.calls.get('call-1').endReason, 'not_enough_participants');
    assert.deepEqual(dependencies.endedRooms, ['call-call-1']);
});

test('POST /notifications/send permits the owner to invite only pending participants', async (context) => {
    const dependencies = createDependencies();
    const baseUrl = await startTestServer(context, dependencies);
    const request = (token, recipientId) => fetch(`${baseUrl}/notifications/send`, {
        method: 'POST',
        headers: authorized(token, { 'content-type': 'application/json' }),
        body: JSON.stringify({ callId: 'call-1', recipientId })
    });

    const acceptedParticipant = await request('token-alice', 'bob');
    assert.equal(acceptedParticipant.status, 403);
    assert.equal((await acceptedParticipant.json()).error.code, 'invalid_recipient');

    const sent = await request('token-alice', 'carol');
    assert.equal(sent.status, 200);
    assert.deepEqual(dependencies.invitations, [{
        recipientId: 'carol',
        callId: 'call-1',
        callerId: 'alice',
        callName: 'Alice'
    }]);

    const nonOwner = await request('token-bob', 'carol');
    assert.equal(nonOwner.status, 403);
    assert.equal((await nonOwner.json()).error.code, 'not_call_owner');
});

test('push tokens are registered and removed only for the authenticated Firebase user', async (context) => {
    const dependencies = createDependencies();
    const baseUrl = await startTestServer(context, dependencies);
    const register = await fetch(`${baseUrl}/notifications/register`, {
        method: 'POST',
        headers: authorized('token-bob', { 'content-type': 'application/json' }),
        body: JSON.stringify({ deviceId: 'install-123', token: 'fcm-device-token' })
    });

    assert.equal(register.status, 200);
    assert.deepEqual(await register.json(), { registered: true });
    assert.equal(dependencies.deviceTokens.get('bob/install-123'), 'fcm-device-token');

    const unregister = await fetch(`${baseUrl}/notifications/register`, {
        method: 'DELETE',
        headers: authorized('token-bob', { 'content-type': 'application/json' }),
        body: JSON.stringify({ deviceId: 'install-123' })
    });
    assert.equal(unregister.status, 200);
    assert.deepEqual(await unregister.json(), { registered: false });
    assert.equal(dependencies.deviceTokens.has('bob/install-123'), false);

    const invalid = await fetch(`${baseUrl}/notifications/register`, {
        method: 'POST',
        headers: authorized('token-bob', { 'content-type': 'application/json' }),
        body: JSON.stringify({ deviceId: '../alice', token: 'fcm-device-token' })
    });
    assert.equal(invalid.status, 400);
});

test('malformed JSON requests receive a client error', async (context) => {
    const baseUrl = await startTestServer(context);
    const response = await fetch(`${baseUrl}/calls/token`, {
        method: 'POST',
        headers: authorized('token-alice', { 'content-type': 'application/json' }),
        body: '{'
    });

    assert.equal(response.status, 400);
    assert.equal((await response.json()).error.code, 'invalid_json');
});

test('an app that cannot encrypt can never start, answer, rejoin or enter a call', async (context) => {
    const dependencies = createDependencies();
    const baseUrl = await startTestServer(context, dependencies);
    const post = (path, token, body) => fetch(`${baseUrl}${path}`, {
        method: 'POST',
        headers: authorized(token, { 'content-type': 'application/json' }),
        body: JSON.stringify(body)
    });
    const refused = [
        await post('/api/calls', 'token-alice', {
            name: 'Old app', callerId: 'alice', conversationId: 'conversation-1', participantIds: ['bob']
        }),
        await post('/api/calls/call-1/accept', 'token-carol', { userId: 'carol' }),
        await post('/api/calls/call-1/rejoin', 'token-bob', {}),
        await post('/calls/token', 'token-bob', { callId: 'call-1' }),
        await post('/calls/token', 'token-bob', { callId: 'call-1', encryption: true })
    ];
    for (const response of refused) {
        assert.equal(response.status, 426);
        assert.equal((await response.json()).error.code, 'app_update_required');
    }
    assert.equal(dependencies.calls.has('new-call'), false);
    assert.equal(dependencies.invitations.length, 0);
    assert.equal(dependencies.calls.get('call-1').participants.carol.status, 'declined');
});

test('declining still works from an app that cannot encrypt', async (context) => {
    const dependencies = createDependencies();
    const baseUrl = await startTestServer(context, dependencies);
    const response = await fetch(`${baseUrl}/api/calls/call-1/decline`, {
        method: 'POST',
        headers: authorized('token-carol', { 'content-type': 'application/json' }),
        body: JSON.stringify({ userId: 'carol' })
    });
    assert.equal(response.status, 200);
});

test('a call needs a key name, and one started without encryption gives out no room tokens', async (context) => {
    const dependencies = createDependencies();
    const baseUrl = await startTestServer(context, dependencies);
    const post = (path, body) => fetch(`${baseUrl}${path}`, {
        method: 'POST',
        headers: authorized('token-alice', { 'content-type': 'application/json' }),
        body: JSON.stringify({ encryption: 1, ...body })
    });
    const call = { name: 'Call', callerId: 'alice', conversationId: 'conversation-1', participantIds: ['bob'] };
    assert.equal((await post('/api/calls', call)).status, 400);
    assert.equal((await post('/api/calls', { ...call, callKey: 'short' })).status, 400);
    assert.equal((await post('/api/calls', { ...call, callKey: 'has/a/slash/in/its/name' })).status, 400);
    delete dependencies.calls.get('call-1').callKey;
    const token = await post('/calls/token', { callId: 'call-1' });
    assert.equal(token.status, 409);
    assert.equal((await token.json()).error.code, 'call_not_encrypted');
});

const NEW_CALL = {
    name: 'Mom', callerId: 'alice', callerName: 'Mom', conversationId: 'conversation-1',
    callKey: KEY, encryption: 1, participantIds: ['bob']
};

async function client(context, dependencies) {
    const baseUrl = await startTestServer(context, dependencies);
    return async (path, token, body) => {
        const response = await fetch(`${baseUrl}${path}`, {
            method: 'POST',
            headers: authorized(token, { 'content-type': 'application/json' }),
            body: JSON.stringify({ encryption: 1, ...body })
        });
        const json = await response.json();
        return { status: response.status, code: json.error?.code, json };
    };
}

test('a call starts only between current members of an open personal chat', async (context) => {
    const dependencies = createDependencies();
    const post = await client(context, dependencies);
    const chat = dependencies.conversations.get('conversation-1');
    const members = { ...chat };
    const refused = [
        ['someone else\'s chat', { participantIds: ['bob', 'carol'] }],
        ['an invitee outside the chat', { participantIds: ['alice', 'carol'] }],
        ['a closed chat', { closedAt: 1 }],
        ['a support ticket', { type: 'SUPPORT' }],
        ['a chat without members', { participantIds: undefined }]
    ];
    for (const [label, change] of refused) {
        dependencies.conversations.set('conversation-1', { ...members, ...change });
        const result = await post('/api/calls', 'token-alice', NEW_CALL);
        assert.deepEqual([result.status, result.code], [403, 'not_chat_member'], label);
    }
    dependencies.conversations.set('conversation-1', members);
    for (const conversationId of ['direct', 'missing']) {
        const result = await post('/api/calls', 'token-alice', { ...NEW_CALL, conversationId });
        assert.deepEqual([result.status, result.code], [403, 'not_chat_member'], conversationId);
    }
    const staff = await post('/api/calls', 'token-staff', NEW_CALL);
    assert.deepEqual([staff.status, staff.code], [403, 'role_not_allowed']);
    assert.equal(dependencies.calls.has('new-call'), false);
    assert.equal(dependencies.invitations.length, 0);

    // The oldest one to one chats have no type.
    dependencies.conversations.set('conversation-1', { ...members, type: undefined, participantIds: ['alice', 'bob'] });
    assert.equal((await post('/api/calls', 'token-alice', NEW_CALL)).status, 201);
});

test('the shown names come from the chat or the account, never from the phone', async (context) => {
    const dependencies = createDependencies();
    const post = await client(context, dependencies);
    const started = await post('/api/calls', 'token-alice', NEW_CALL);
    assert.deepEqual([started.json.callerName, started.json.name], ['alice_real', 'bob_real']);
    assert.equal(dependencies.invitations[0].callName, 'alice_real');

    dependencies.conversations.get('conversation-1').participantUsernames = { alice: 'alice', bob: ' ' };
    const unnamed = await post('/api/calls', 'token-alice', NEW_CALL);
    assert.deepEqual([unnamed.json.callerName, unnamed.json.name], ['alice_account', 'Private call']);
    assert.equal(dependencies.invitations[1].callName, 'alice_account');
});

test('someone removed from the chat cannot answer, rejoin, get a token or be rung again', async (context) => {
    const dependencies = createDependencies();
    const post = await client(context, dependencies);
    const chat = dependencies.conversations.get('conversation-1');
    const call = dependencies.calls.get('call-1');
    const status = (result) => [result.status, result.code];

    chat.participantIds = ['alice', 'bob'];
    assert.deepEqual(status(await post('/api/calls/call-1/accept', 'token-carol', { userId: 'carol' })), [403, 'not_chat_member']);
    assert.equal(call.participants.carol.status, 'pending');
    assert.deepEqual(status(await post('/notifications/send', 'token-alice', { callId: 'call-1', recipientId: 'carol' })),
        [403, 'not_chat_member']);
    assert.equal(dependencies.invitations.length, 0);
    call.participants.carol = { status: 'declined' };
    assert.deepEqual(status(await post('/api/calls/call-1/rejoin', 'token-carol', {})), [403, 'not_chat_member']);
    call.participants.carol = { status: 'accepted' };
    assert.deepEqual(status(await post('/calls/token', 'token-carol', { callId: 'call-1' })), [403, 'not_chat_member']);

    // The people still in the chat are not affected, and leaving always works.
    assert.equal((await post('/calls/token', 'token-bob', { callId: 'call-1' })).status, 200);
    assert.equal((await post('/api/calls/call-1/leave', 'token-carol', {})).status, 200);
    assert.equal((await post('/api/calls/call-1/decline', 'token-carol', { userId: 'carol' })).status, 409);
});

test('when the chat cannot be read nobody starts or enters a call, and leaving still works', async (context) => {
    const dependencies = createDependencies();
    dependencies.loadConversation = async () => { throw new Error('Firestore unavailable'); };
    const post = await client(context, dependencies);
    for (const [path, token, body] of [
        ['/api/calls', 'token-alice', NEW_CALL],
        ['/api/calls/call-1/accept', 'token-carol', { userId: 'carol' }],
        ['/calls/token', 'token-bob', { callId: 'call-1' }]
    ]) {
        const result = await post(path, token, body);
        assert.deepEqual([result.status, result.code], [503, 'chat_check_failed'], path);
    }
    // The invitation is still there, so answering can be tried again.
    assert.equal(dependencies.calls.get('call-1').participants.carol.status, 'pending');
    dependencies.calls.get('call-1').participants.carol = { status: 'declined' };
    assert.equal((await post('/api/calls/call-1/rejoin', 'token-carol', {})).status, 503);
    assert.equal((await post('/api/calls/call-1/leave', 'token-bob', {})).status, 200);
});
