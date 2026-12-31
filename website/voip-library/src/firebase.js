'use strict';

const { applicationDefault, cert, getApps, initializeApp } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');
const { getDatabase } = require('firebase-admin/database');
const { initializeFirestore } = require('firebase-admin/firestore');
const { getMessaging } = require('firebase-admin/messaging');
const { FirebaseCallStore } = require('./calls');

const INVALID_TOKEN_CODES = new Set([
    'auth/argument-error',
    'auth/id-token-expired',
    'auth/id-token-revoked',
    'auth/invalid-id-token'
]);

const CHAT_LOOKUP_TIMEOUT_MS = 8_000;

function parseServiceAccountJson(value) {
    if (typeof value !== 'string' || value.trim().length === 0) return null;

    let serviceAccount;
    try {
        serviceAccount = JSON.parse(value);
    } catch (error) {
        throw new Error('FIREBASE_SERVICE_ACCOUNT_JSON must contain valid JSON', { cause: error });
    }
    if (!serviceAccount || typeof serviceAccount !== 'object' || Array.isArray(serviceAccount)) {
        throw new Error('FIREBASE_SERVICE_ACCOUNT_JSON must contain a JSON object');
    }
    return serviceAccount;
}

function createFirebaseAdapters({
    database,
    auth,
    messaging,
    firestore,
    callsPath,
    usersPath,
    chatLookupTimeoutMs = CHAT_LOOKUP_TIMEOUT_MS
}) {
    if (!database || !auth || !messaging || !firestore) {
        throw new TypeError('database, auth, messaging, and firestore are required');
    }

    const callStore = new FirebaseCallStore(database, { callsPath, usersPath });
    return {
        callStore,
        async verifyIdToken(token) {
            try {
                return await auth.verifyIdToken(token, true);
            } catch (error) {
                if (INVALID_TOKEN_CODES.has(error.code)) return null;
                throw error;
            }
        },
        async verifyUserIds(userIds) {
            const results = await Promise.all(userIds.map(async (uid) => {
                try {
                    await auth.getUser(uid);
                    return true;
                } catch (error) {
                    if (error.code === 'auth/user-not-found') return false;
                    throw error;
                }
            }));
            return results.every(Boolean);
        },
        // Reads the chat itself, which only the app's own rules and Functions can change. A slow lookup fails instead of
        // starting a call long after the caller gave up.
        async loadConversation(conversationId) {
            if (typeof conversationId !== 'string' || !/^[A-Za-z0-9_-]{1,400}$/.test(conversationId)) return null;
            let timer;
            const timeout = new Promise((_resolve, reject) => {
                timer = setTimeout(() => reject(new Error('The chat lookup timed out')), chatLookupTimeoutMs);
            });
            try {
                const snapshot = await Promise.race([
                    firestore.collection('conversations').doc(conversationId).get(),
                    timeout
                ]);
                return snapshot.exists ? snapshot.data() : null;
            } finally {
                clearTimeout(timer);
            }
        },
        async loadUsername(uid) {
            // The account directory is written only by the server. A display name can be changed by its owner.
            const rows = await firestore.collection('accountDirectory').where('uid', '==', uid).get();
            const address = ((await auth.getUser(uid)).email || '').toLowerCase();
            const signIn = /^([a-z0-9_]{4,24})@(users|safe|staff|admin)\.olive\.invalid$/.exec(address)?.[1] || '';
            const row = rows.docs.find((entry) => entry.id === signIn) || rows.docs[0];
            return row?.id || signIn;
        },
        async sendInvitation({ recipientId, callId, callerId, callName }) {
            const tokens = await callStore.getFcmTokens(recipientId);
            if (tokens.length === 0) {
                const error = new Error('Recipient has no registered FCM tokens');
                error.code = 'no_fcm_tokens';
                throw error;
            }

            const result = await messaging.sendEachForMulticast({
                tokens,
                data: {
                    type: 'call_invitation',
                    callId,
                    callerId,
                    recipientId,
                    callName: callName || ''
                },
                // Without this an idle phone may hold the message back and ring late.
                android: { priority: 'high' }
            });
            if (result.successCount === 0) {
                const error = new Error('Firebase could not deliver the call invitation');
                error.code = 'notification_delivery_failed';
                throw error;
            }
            return { sent: result.successCount, failed: result.failureCount };
        }
    };
}

function initializeFirebaseAdapters({
    databaseUrl = process.env.FIREBASE_DATABASE_URL,
    serviceAccountJson = process.env.FIREBASE_SERVICE_ACCOUNT_JSON,
    callsPath = process.env.FIREBASE_CALLS_PATH || 'calls',
    usersPath = process.env.FIREBASE_USERS_PATH || 'users'
} = {}) {
    if (!databaseUrl) throw new Error('Set FIREBASE_DATABASE_URL before starting the API');
    const serviceAccount = parseServiceAccountJson(serviceAccountJson);
    const app = getApps()[0] || initializeApp({
        credential: serviceAccount ? cert(serviceAccount) : applicationDefault(),
        databaseURL: databaseUrl
    });

    return createFirebaseAdapters({
        database: getDatabase(app),
        auth: getAuth(app),
        messaging: getMessaging(app),
        // Plain HTTPS reads, because the hosting provider may not allow gRPC. The emulator only accepts gRPC here.
        firestore: initializeFirestore(app, { preferRest: !process.env.FIRESTORE_EMULATOR_HOST }),
        callsPath,
        usersPath
    });
}

module.exports = {
    createFirebaseAdapters,
    initializeFirebaseAdapters,
    parseServiceAccountJson
};
