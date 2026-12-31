'use strict';

const { getParticipantStatus } = require('./calls');

const ROOM_PREFIX = 'call-';
const SWEEP_INTERVAL_MS = 5_000;

// The same rule as for entering a room: only members of an open personal or group chat may be in its calls.
function chatMembers(chat) {
    const type = chat?.type ?? 'DIRECT';
    if (!chat || chat.closedAt || !['DIRECT', 'GROUP'].includes(type)) return [];
    return Array.isArray(chat.participantIds) ? chat.participantIds : [];
}

// Takes people who are no longer in the chat out of its running calls. It works from the rooms that are open now, so
// anything that fails is simply tried again on the next run, also after a restart of this server.
function createMembershipSweep({ callStore, loadConversation, liveKit, logger = console }) {
    async function checkRoom(roomName) {
        const callId = roomName.slice(ROOM_PREFIX.length);
        const identities = await liveKit.listIdentities(roomName);
        const call = await callStore.getCall(callId);
        // A room without a record may belong to another installation that shares the LiveKit project.
        if (!call) return;
        if (call.status !== 'active') {
            await liveKit.endRoom(roomName);
            return;
        }
        // A chat that cannot be read removes nobody. It is read again on the next run.
        const members = chatMembers(await loadConversation(call.conversationId));
        // Also people who are not connected just now: the token they hold would still let them back in.
        const everyone = new Set([...identities, call.callerId, ...Object.keys(call.participants || {})]);
        const failed = new Set();
        for (const identity of [...everyone].filter((id) => !members.includes(id))) {
            try {
                await liveKit.removeParticipant(roomName, identity);
            } catch (error) {
                // LiveKit revokes the token and then says that the person is not in the room.
                if (identities.includes(identity) || error?.code !== 'not_found') {
                    failed.add(identity);
                    logger.warn?.('Could not remove a call participant:', error);
                }
            }
        }
        // Somebody who left the chat also leaves the call's record, even if their phone is not connected just now.
        const accepted = [call.callerId, ...Object.keys(call.participants || {})]
            .filter((id) => !failed.has(id) && !members.includes(id) && getParticipantStatus(call, id) === 'accepted');
        for (const userId of accepted) {
            const updated = await callStore.leaveCall(callId, userId);
            if (updated?.status === 'ended') {
                await liveKit.endRoom(roomName);
                return;
            }
        }
    }

    return async function sweep() {
        const roomNames = (await liveKit.listRoomNames()).filter((name) => name.startsWith(ROOM_PREFIX));
        const results = await Promise.allSettled(roomNames.map(checkRoom));
        for (const result of results) {
            if (result.status === 'rejected') logger.warn?.('Could not check who is in a call:', result.reason);
        }
    };
}

// Runs one sweep at a time until the returned function is called.
function startMembershipSweep(sweep, { intervalMs = SWEEP_INTERVAL_MS, logger = console } = {}) {
    let timer;
    let stopped = false;
    async function run() {
        try {
            await sweep();
        } catch (error) {
            logger.warn?.('Could not list the running calls:', error);
        }
        if (!stopped) timer = setTimeout(run, intervalMs);
    }
    timer = setTimeout(run, intervalMs);
    return () => {
        stopped = true;
        clearTimeout(timer);
    };
}

module.exports = { createMembershipSweep, startMembershipSweep, SWEEP_INTERVAL_MS };
