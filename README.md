# Hito Bridge

An experimental companion-app prototype for an existing Hito hardware wallet. The Android app is the easiest route for direct NFC testing; an iOS/CoreNFC prototype is also kept in `HitoBridge.xcodeproj`.

## Android app (recommended)

Open this repository's root folder in Android Studio (recent version with Android SDK 35 support), let Gradle sync, then connect an NFC-capable Android phone with USB debugging enabled and press **Run**. The phone must have Google Play services for the QR scanner module. NFC cannot be tested in an emulator.

The Android app:

- Accepts an Ethereum address and a prebuilt unsigned transaction as hex.
- Writes the public Hito Link request format `eth.send:<address>:<unsigned_transaction>` to an NDEF text record over NFC.
- Scans a `0x`-prefixed signed-transaction QR from Hito and lets you copy its value.
- Does not ask for or store a seed phrase/private key, build transactions, or broadcast to a blockchain.

On the Hito, unlock it and open **SEND**, enter the request in Hito Bridge, tap **Send**, then tap the back of the Android phone near the Hito NFC area. Check the transaction details on Hito and approve there. After Hito shows its signed-transaction QR, scan it in the app.

Protocol reference: [Hito Link](https://github.com/mishabunte/hito-link). The implementation follows its documented NDEF payload format; it has not yet been tested against firmware 0.4.6'10 / bootloader 0.6.4'8.

## iOS prototype

Open `HitoBridge.xcodeproj` on a Mac with Xcode, set a signing team, and install on a physical iPhone. NFC cannot be tested in the iOS Simulator. Safari alone cannot write NFC to Hito on iPhone.

## Important security limits

This is an experimental bridge, not an audited wallet. It accepts raw transaction hex and does not independently decode or verify chain ID, recipient, amount, or contract calls. It does not construct or broadcast a transaction. Test with testnet only; inspect every transaction on the Hito screen before signing. Do not use real funds until the complete flow is independently tested and reviewed. Never enter a seed phrase or private key into this app.
