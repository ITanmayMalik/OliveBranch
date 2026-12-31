const test = require('node:test');
const assert = require('node:assert/strict');
const { createMembershipSweep } = require('../src/membership');

test('one failed eviction does not leave another removed member listening', async () => {
    const removed = [], left = [];
    const sweep = createMembershipSweep({
        logger: {warn() {}},
        loadConversation: async () => ({participantIds: ['alice']}),
        callStore: {
            getCall: async () => ({callerId: 'alice', status: 'active', participants: {
                bob: {status: 'accepted'}, carol: {status: 'accepted'}
            }}),
            leaveCall: async (_, id) => left.push(id)
        },
        liveKit: {
            listRoomNames: async () => ['call-1'],
            listIdentities: async () => ['alice', 'bob', 'carol'],
            async removeParticipant(_, id) {
                if (id === 'bob') throw new Error('unavailable');
                removed.push(id);
            }
        }
    });
    await sweep();
    assert.deepEqual(removed, ['carol']);
    assert.deepEqual(left, ['carol']);
});
