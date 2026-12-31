'use strict';

const { AccessToken, RoomServiceClient } = require('livekit-server-sdk');

function createLiveKitTokenIssuer({ serverUrl, apiKey, apiSecret, ttl = '5m', roomService, clock = Date.now }) {
    if (!serverUrl || !apiKey || !apiSecret) {
        throw new TypeError('serverUrl, apiKey, and apiSecret are required');
    }

    const rooms = roomService || new RoomServiceClient(
        serverUrl.replace(/^wss:/, 'https:').replace(/^ws:/, 'http:'),
        apiKey,
        apiSecret
    );
    return {
        async issueToken(identity, roomName) {
            const token = new AccessToken(apiKey, apiSecret, { identity, ttl });
            token.addGrant({
                roomJoin: true,
                room: roomName,
                canPublish: true,
                canSubscribe: true
            });
            return {
                serverUrl,
                roomName,
                token: await token.toJwt()
            };
        },
        async endRoom(roomName) {
            await rooms.deleteRoom(roomName);
        },
        async listRoomNames() {
            return (await rooms.listRooms()).map((room) => room.name);
        },
        async listIdentities(roomName) {
            return (await rooms.listParticipants(roomName)).map((participant) => participant.identity);
        },
        // Disconnects the person and refuses the room tokens they already hold.
        async removeParticipant(roomName, identity) {
            await rooms.removeParticipant(roomName, identity, {
                revokeTokenTs: BigInt(Math.floor(clock() / 1000) + 1)
            });
        }
    };
}

module.exports = { createLiveKitTokenIssuer };
