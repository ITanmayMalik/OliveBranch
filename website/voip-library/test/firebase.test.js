'use strict';

const assert = require('node:assert/strict');
const test = require('node:test');
const { createFirebaseAdapters, parseServiceAccountJson } = require('../src/firebase');

test('parseServiceAccountJson returns null when inline credentials are not configured', () => {
    assert.equal(parseServiceAccountJson(undefined), null);
    assert.equal(parseServiceAccountJson('  '), null);
});

test('parseServiceAccountJson parses an inline Firebase service account', () => {
    assert.deepEqual(
        parseServiceAccountJson(JSON.stringify({
            project_id: 'olive',
            client_email: 'firebase-admin@example.test',
            private_key: 'private-key'
        })),
        {
            project_id: 'olive',
            client_email: 'firebase-admin@example.test',
            private_key: 'private-key'
        }
    );
});

test('parseServiceAccountJson rejects malformed inline credentials', () => {
    assert.throws(
        () => parseServiceAccountJson('{not-json}'),
        /FIREBASE_SERVICE_ACCOUNT_JSON must contain valid JSON/
    );
    assert.throws(
        () => parseServiceAccountJson('[]'),
        /FIREBASE_SERVICE_ACCOUNT_JSON must contain a JSON object/
    );
});

function adapters(get) {
    const requested = [];
    const firebase = createFirebaseAdapters({
        database: { ref: () => ({}) },
        auth: { getUser: async () => ({ displayName: 'made_up', email: 'alice_real@users.olive.invalid' }) },
        messaging: {},
        firestore: { collection: (name) => ({
            doc: (id) => { requested.push(`${name}/${id}`); return { get }; },
            where: () => ({ get: async () => ({ docs: [] }) })
        }) },
        chatLookupTimeoutMs: 20
    });
    return { firebase, requested };
}

test('chats are read from Firestore and odd IDs never reach it', async () => {
    const { firebase, requested } = adapters(async () => ({ exists: true, data: () => ({ type: 'GROUP' }) }));
    assert.deepEqual(await firebase.loadConversation('a--b'), { type: 'GROUP' });
    for (const id of ['a/messages/b', '..', '', undefined]) assert.equal(await firebase.loadConversation(id), null);
    assert.deepEqual(requested, ['conversations/a--b']);
    assert.equal(await firebase.loadUsername('alice'), 'alice_real');
    assert.equal(await adapters(async () => ({ exists: false })).firebase.loadConversation('gone'), null);
});

test('a failed or very slow chat lookup is an error, not a missing chat', async () => {
    await assert.rejects(adapters(async () => { throw new Error('denied'); }).firebase.loadConversation('a--b'), /denied/);
    await assert.rejects(adapters(() => new Promise(() => {})).firebase.loadConversation('a--b'), /timed out/);
});
