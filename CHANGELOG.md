# Changelog

## 0.8.0

### New: PairSpot Starter (optional)

Start the PairSpot service on the phone itself after a reboot, **without a PC**. Starting from the PC
stays the recommended way; the Starter is an optional second app in the release.

- Pair it once with Android's *Wireless debugging* (pairing code via a notification).
- Every start asks for your fingerprint or PIN. The key stays in the phone's Keystore and cannot be exported.
- If *Wireless debugging* was off, the Starter asks you to switch it on and switches it off again
  after the start.
- Shows whether the service is running and offers "Restart service".
- No background work: no service, no boot receiver, no alarms. English and German.

### PairSpot

- Help page: new section "Starting without a PC".
- Answers the Starter (and only the Starter, same signing key) whether its service is running.

### Install and release

- `install.cmd` asks whether to install the Starter too (`-Starter` / `-NoStarter` answer ahead).
- Both APKs are signed with the same throwaway key, so the Starter only works with the PairSpot of
  the same release. The release contains the Windows ZIP and both APKs individually, with checksums
  and build provenance attestation.

### Updating from 0.7.x

As always, a new release has a new key: `install.cmd` removes the old version, so PairSpot's settings
have to be set up again. If you use the Starter, pair it again after every update and remove the old
`pairspot-starter@phone` entry under *Wireless debugging*.
