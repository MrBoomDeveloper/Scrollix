# WhatsApp provider

This module implements WhatsApp (`com.whatsapp`, version 2.26.48.75) for
Scrollix. It is being built by reverse-engineering the APK in the repository
root and validating every step against the live server; nothing here is copied
from a third-party client.

## Status

Implemented and verified against `g.whatsapp.net:5222`:

- TLS connection to the chat endpoint (IPv4/IPv6 through the default socket
  factory, SNI + hostname verification).
- The protobuf envelope for the Noise handshake (`HandshakeMessage`,
  `ClientHello`, `ServerHello`, `ClientFinish`).
- `Noise_XX_25519_AESGCM_SHA256` with WhatsApp's quirks (see below), including
  the certificate chain payload.
- Transport-key derivation and length-prefixed encrypted frames.
- The binary node codec: the token dictionary recovered from the APK
  (`X.C1oQ`), node decoding with the `TreeNodeReader` semantics
  (`X.AnonymousClass114`), and the per-frame compression flag.
- Binary node encoding (`WaBinaryWriter`, token compression included) and the
  companion pairing request (`WaPairing`, `DevicePairingData`, `DeviceProps`).
- A `ClientPayload`/`UserAgent`/`WebInfo` builder. A login attempt with a
  number the server does not know is answered with
  `<failure reason="401" location="…"/>`, decoded end-to-end.

Not implemented yet:

- The registration flow itself (SMS code, `xmlns="encrypt"` IQs).
- Companion pairing is signed correctly now (`WaXEdDsa`, `WaIdentityKeys`:
  Montgomery identity key plus an XEdDSA-signed pre-key), but the server still
  answers `<failure reason="405" location="…"/>`, so some other part of the
  pairing payload or flow is still off. The phone-side `pair-success` handling
  is not written either.
- Signal (libsignal) message encryption, prekeys, sender keys, ML-KEM1119
  prekeys, media key derivation and the media CDN.
- Certificate signature verification: the chain is parsed but not trusted. The
  pinned long-term key is known (see below); verification needs XEdDSA over
  Curve25519.
- The `AccountSession` implementation and account UI. The provider stays out of
  `ProviderRegistry` until sign-in works, so no dead account option appears.

## Protocol notes from the APK

### Transport

| Property | Value |
| --- | --- |
| Endpoint | `g.whatsapp.net:5222` |
| TLS | from the first byte; the APK's pin is the server certificate (`*.whatsapp.net`) |
| Preamble | `57 41 06 03` (`WA`, protocol 6, stream 3), written before the handshake |
| Framing | 3-byte big-endian length + payload; a server frame starting with `GOA` is a rejected resume |

The APK's `ConnectionThread` writes the preamble, then the length-prefixed
handshake, then keeps using 3-byte frames for the encrypted transport.

### Noise handshake

The APK class `C38631mh` (Noise handshake) and `C38481mR` (socket handshake)
give the following:

- Pattern: `Noise_XX_25519_AESGCM_SHA256`, padded with zero bytes to 32
  (`Arrays.copyOf(..., 32)`), so the pattern constant is exactly 32 bytes.
- Prologue: the same four-byte preamble `WA\x06\x03`. The hash starts as
  `SHA-256(pattern || prologue)`; the chaining key starts as the pattern.
- Each message mixes its DH secret with `HKDF(ikm = dh, salt = chainingKey,
  info = "" , 64 bytes)`; the first half becomes the new chaining key, the
  second half the AES-256-GCM key.
- **AES-GCM associated data is the current handshake hash.** This is not part
  of the Noise spec; the APK passes its hash state as AAD
  (`C38671mm.A00(hash, counter, ciphertext)`). Without it every tag fails.
- Nonce: 12 bytes, four zero bytes then the 64-bit counter big-endian. Each
  direction resets the counter when a new key is mixed.
- After the handshake, `HKDF(ikm = "", salt = chainingKey, 64)` yields the
  client-to-server key and then the server-to-client key.

`HandshakeMessage` field numbers (`com.whatsapp.proto` generated classes):

```
HandshakeMessage { clientHello = 2, serverHello = 3, clientFinish = 4 }
ClientHello { ephemeral = 1, static = 2, payload = 3, useExtended = 4,
              extendedCiphertext = 5, paddedBytes = 6,
              sendServerHelloPaddedBytes = 7, simulateXxkemFs = 8,
              pqMode = 9, extendedEphemeral = 10 }
ServerHello { ephemeral = 1, static = 2, payload = 3, extendedStatic = 4,
              paddingBytes = 5, extendedCiphertext = 6 }
ClientFinish { static = 1, payload = 2, extendedCiphertext = 3,
               paddedBytes = 4, simulateXxkemFs = 5 }
```

Handshake sequence (matches the APK's operation labels `ECDH_EE`,
`ECDH_ES`, `ECDH_SE`):

1. Client hello: `e_c` public key, mixed into the hash.
2. Server hello: hash `e_s`, mix DH `ee`, decrypt the server static key, mix
   DH `es`, decrypt the certificate chain payload.
3. Client finish: encrypt `s_c` public key, mix DH `se`, encrypt the login
   payload.

### Certificates

The decrypted payload is `CertChain { leaf = 1, intermediate = 2 }`, each entry
`NoiseCertificate { details = 1, signature = 2 }` with
`NoiseCertificateDetails { serial = 1, issuerSerial = 2, key = 3,
notBefore = 4, notAfter = 5 }`. The leaf key is the server's Noise static key;
the intermediate issuer serial is 0. The APK pins the intermediate's signing
key as `WhatsAppLongTerm1`:

```
14 23 75 57 4d 0a 58 71 66 aa e7 1e be 51 64 37
c4 a2 8b 73 e3 69 5c 6c e1 f7 f9 54 5d a8 ee 6b
```

Signatures are Curve25519 (XEdDSA), not Ed25519.

### Binary nodes

Decrypted transport frames start with a compression flag: `0` for a raw node,
`2` for a zlib-deflated one (`TreeNodeWriter` writes the flag, then wraps the
node with `DeflaterOutputStream`).

The node format (from `X.AnonymousClass114`, the reader, and `X.C00401ne`, the
writer):

1. List size byte: `0` (empty), `248` + byte, or `249` + 16-bit big-endian.
   The size counts `attributes * 2 + 1`, plus one when the node has children or
   content.
2. Tag token, then `(size - 1) / 2` attribute key/value token pairs.
3. If the size is even, one more byte decides the rest: `0`/`248`/`249` mean a
   child list follows, otherwise the byte is a content token (a plain token
   string, or `251`-`255` for byte strings).
4. Token `2` as the tag is the stream-end marker and yields no node.

Token markers: `250` JID pair, `244` JID interop tuple, `247` device JID,
`251` packed hex, `252`/`253`/`254` byte strings of 1/3/4 byte lengths, `255`
packed nibbles. Tokens `3`-`235` are single-byte; `236`-`239` are followed by a
secondary byte. The dictionary is `X.C1oQ`: 236 single-byte entries and four
256-entry secondary tables.

### ClientPayload

`ClientPayload` (`X.C1k5`) fields used by a login: `username = 1` (phone
number), `passive = 3`, `userAgent = 5`, `webInfo = 6`, `pushName = 7`,
`shortConnect = 10`, `connectType = 12`, `connectReason = 13`, `device = 18`.
`UserAgent` (`X.C1kV`): `platform = 1` (`ANDROID = 0`, `IOS = 1`, `WEB = 14`),
`appVersion = 2`, `mcc = 3`, `mnc = 4`, `osVersion = 5`, `manufacturer = 6`,
`device = 7`, `osBuildNumber = 8`, `phoneId = 9`, `releaseChannel = 10`,
`localeLanguage = 11`, `localeCountry = 12`, `deviceBoard = 13`,
`deviceType = 15`. `WebInfo` (`X.C1mA`): `webSubPlatform = 4`, `browser = 5`,
`browserVersion = 6`.

Observed server behaviour: an empty payload makes the server close right after
`ClientFinish`; a payload with a phone number it does not know returns
`<failure reason="401" location="…"/>` (the location varies per server).

### Companion pairing

A companion registration is a passive `ClientPayload` (`passive = true`,
`userAgent` and `webInfo` for a browser) carrying `devicePairingData = 19`:

```
DevicePairingData { eRegid = 1, eKeytype = 2, eIdent = 3, eSkeyId = 4,
                    eSkeyVal = 5, eSkeySig = 6, buildHash = 7,
                    deviceProps = 8 }
DeviceProps { os = 1, version = 2, platformType = 3, requireFullSync = 4,
              historySyncConfig = 5, deviceName = 6 }
```

`eRegid` is four big-endian bytes, `eKeytype` is `05` (Signal bundle),
`eSkeyId` three big-endian bytes, and `buildHash` is the four-byte app version.
The payload goes into the Noise `ClientFinish`. `eSkeySig` is XEdDSA over
`eSkeyVal` with the identity key — `WaXEdDsa` implements that, and its Edwards
arithmetic is cross-checked against JCA Ed25519 key derivation. A correctly
signed registration is still answered with
`<failure reason="405" location="…"/>`, so the server rejects something else
(most likely a missing companion field or the wrong connection type). A second, binary `<iq xmlns="encrypt">` with `<registration
bytes>` and a `<pair-device>` holding 32-byte `<ref>` entries is what the APK
additionally sends (`X.C00401ne` builds it, `X.AnonymousClass114` reads the
replies); the QR code encodes a ref.

With valid keys the flow should continue with a server-sent
`<pair-device>`/`ref` rotation and a `<pair-success>` from the phone, handled
today by the APK's `pair-device`/`pair-success`/`ref` IQ handlers.

### What the APK also reveals for the next steps

- The APK ships the full Signal stack: `org.signal.libsignal.protocol.*`,
  sender keys, `PreKeyBundle`, `SessionBuilder`, identity keys, one-time
  prekeys and ML-KEM512 PQ prekeys (`libsignal` + `KEMKeyType`).
- Media keys are the classic strings `WhatsApp Image Keys`,
  `WhatsApp Video Keys`, `WhatsApp Audio Keys`, `WhatsApp Document Keys`
  (HKDF-SHA256 expansion of the 32-byte media key) — the media CDN and
  decryption come later.
- `libs.so` is a Superpack archive: the protocol/token tables are inside the
  native payload, which is why the binary-node dictionary has to be recovered
  separately (see `TreeNodeWriter`/`TreeNodeReader` references in the dex).

## Layout

- `src/network/WaProto` — protobuf wire codec.
- `src/network/WaHandshakeProto` — the handshake messages.
- `src/network/WaNoiseCertificate` — certificate-chain parsing.
- `src/network/WaTokenDictionary`, `WaBinaryNode` — the node token tables and
  decoder.
- `src/network/WaFrameCodec` — compression flag and zlib inflation.
- `src/network/WaClientPayload` — `ClientPayload`/`UserAgent`/`WebInfo`
  encoding.
- `src/network/WaBinaryWriter` — node encoding with dictionary compression.
- `src/network/WaPairing` — `DevicePairingData`, `DeviceProps` and the
  registration `iq` builder.
- `src/network/WaXEdDsa` — XEdDSA sign/verify and identity-key generation
  (actuals use `BigInteger` Edwards arithmetic).
- `src/network/WhatsAppCrypto`, `src@*/network/WaPlatformCrypto` — HKDF and
  the JCA primitives (X25519, AES-GCM, SHA-256/HMAC).
- `src/network/NoiseHandshake` — handshake state machine, cipher state and
  encrypted transport frames.
- `src/network/WhatsAppSocket`, `src@*/network/WhatsAppSocket` — TLS stream.
- `src/network/WhatsAppConnection` — handshake client and transport wrapper.

## Tests

`whatsapp/test/NoiseHandshakeTranscriptTest` replays a real server handshake.
The transcript was recorded with the same protocol implementation; it pins the
AAD/prologue/key derivation and fails loudly if any of them changes.

The live checks are opt-in:

```sh
SCROLLIX_WHATSAPP_LIVE=1 ./kotlin test -m whatsapp
```

They pin three server responses: a normal handshake, `<failure reason="401">`
for an unregistered number, and `<failure reason="405">` for a pairing request
signed with random keys.
