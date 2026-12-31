// Deterministic wire-format fixtures. Real encryption is exercised by the web writer tests.
module.exports = (text) => JSON.stringify({
  oliveSealed: 1,
  payload: Buffer.concat([Buffer.alloc(28), Buffer.from(text)]).toString("base64"),
  keys: {owner: {keyId: "11111111-1111-1111-1111-111111111111", epoch: 1,
    algorithm: "RSA-OAEP-256", wrappedKey: Buffer.alloc(384).toString("base64")}},
});
